package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.api.service.TaskMonitor;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.api.service.stream.UserEventFrame;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.common.TestOnly;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * The one stream every admin page keeps attached: the user's own feed. Two
 * sources share the connection —
 * <ul>
 *   <li>the {@link TaskMonitor}'s board, as {@code patch} frames that keep
 *       the header badge and the task dialog current, rendered for the user
 *       on this connection (whether a Cancel appears depends on who looks);</li>
 *   <li>the user's lifecycle ({@link SessionManagement#listen}), as {@code user} frames — a
 *       session opened or titled, a turn started or finished, a tool waiting
 *       for an answer — so a tab learns what happens in the sessions it is
 *       not looking at.</li>
 * </ul>
 *
 * <p>One connection rather than one per source because a browser allows six
 * per host, shared by all its tabs: every stream a page holds is a slot a
 * second tab cannot have.
 *
 * <p>Live only. The page that attaches already shows the current board and
 * the current session list; what it needs is what changes from here on.
 * The heartbeat is also the liveness check: a write that fails drops that
 * subscriber.
 */
@Component
public class UserStream {

    private static final Logger log = LoggerFactory.getLogger(UserStream.class);

    /**
     * The stream's channel id AND the DOM id of the header element the SPA
     * looks for: it keeps a stream attached only while an element with the
     * channel's id is mounted.
     */
    public static final String CHANNEL_ID = "user-stream";
    public static final String STREAM_URL = "/admin/api/stream";

    /** SSE comment keeping idle connections alive through proxies. */
    private static final long HEARTBEAT_SECONDS = 20;

    private record Attached(Subscription tasks, ai.mindconnect.agent.session.port.in.Subscription events) {
        void close() {
            if (tasks != null) tasks.close();
            events.close();
        }
    }

    /** Absent when the host runs no task queue; the stream then carries user events only. */
    private final TaskMonitor taskMonitor;
    private final SessionManagement sessionManagement;
    private final ObjectMapper objectMapper;
    private final Map<SseEmitter, Attached> attached = new ConcurrentHashMap<>();
    /** The namespace a user chose last — asked on every board frame, so a switch shows without a reload. */
    private final java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> activeNamespace;
    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "user-stream-heartbeat");
        t.setDaemon(true);
        return t;
    });

    @TestOnly
    public UserStream(Optional<TaskMonitor> taskMonitor, SessionManagement sessionManagement, ObjectMapper objectMapper) {
        this(taskMonitor, sessionManagement, objectMapper, user -> Optional.empty());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public UserStream(Optional<TaskMonitor> taskMonitor, SessionManagement sessionManagement, ObjectMapper objectMapper,
                      org.springframework.beans.factory.ObjectProvider<ai.mindconnect.user.port.in.UserService> users,
                      org.springframework.beans.factory.ObjectProvider<ai.mindconnect.namespace.port.in.NamespaceService> namespaces) {
        this(taskMonitor, sessionManagement, objectMapper, activeNamespaceOf(users.getIfAvailable(), namespaces.getIfAvailable()));
    }

    UserStream(Optional<TaskMonitor> taskMonitor, SessionManagement sessionManagement, ObjectMapper objectMapper,
               java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> activeNamespace) {
        this.taskMonitor = taskMonitor.orElse(null);
        this.sessionManagement = sessionManagement;
        this.objectMapper = objectMapper;
        this.activeNamespace = activeNamespace;
        pulse.scheduleWithFixedDelay(this::heartbeat, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    @PreDestroy
    void shutdown() {
        pulse.shutdownNow();
        for (var entry : attached.entrySet()) {
            entry.getValue().close();
            try {
                entry.getKey().complete();
            } catch (Exception ignore) {
                // already gone
            }
        }
        attached.clear();
    }

    /**
     * Subscribes a browser tab for {@code userId}. The first thing written
     * is a comment: Spring commits an SseEmitter's headers with its first
     * write, and until then the browser's {@code fetch()} has not resolved
     * — the SPA does not know it holds this connection and a second page
     * render opens another. On a quiet server the first real frame could
     * be the heartbeat, 20 seconds away.
     */
    @TestOnly
    public void attach(SseEmitter emitter, String userId) {
        attach(emitter, userId, null);
    }

    /**
     * @param attachedIn the namespace the attaching request works in — what the board
     *                   shows until the user chooses another; null shows every namespace
     */
    public void attach(SseEmitter emitter, String userId, ai.mindconnect.agent.scope.Namespace attachedIn) {
        try {
            emitter.send(SseEmitter.event().comment("attached"));
        } catch (Exception e) {
            log.debug("User stream for {} could not be opened: {}", userId, e.toString());
            return;
        }
        UserId viewer = UserId.of(userId);
        Subscription taskSubscription = taskMonitor == null ? null : taskMonitor.subscribe(event -> {
            try {
                // The board as this viewer sees it: the namespace they chose last, else the one they attached in.
                ai.mindconnect.agent.scope.Namespace namespace = activeNamespace.apply(viewer).orElse(attachedIn);
                emitter.send(SseEmitter.event()
                        .id(Long.toString(event.seq()))
                        .name("patch")
                        .data(json(TaskMonitorComponent.livePatch(taskMonitor.seenBy(event.value(), viewer, namespace),
                                userId))));
            } catch (Exception e) {
                detach(emitter);
            }
        });
        UserId user = UserId.of(userId);
        var sessionSubscription = sessionManagement.listen(user, event -> {
            try {
                emitter.send(SseEmitter.event().name("user").data(json(UserEventFrame.of(event))));
            } catch (Exception e) {
                detach(emitter);
            }
        });
        Attached previous = attached.put(emitter, new Attached(taskSubscription, sessionSubscription));
        if (previous != null) previous.close();
        log.debug("User stream attached for {} — {} open", userId, attached.size());
    }

    /** The viewer's remembered namespace — while they may still work there; a member who was removed sees it no more. */
    private static java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> activeNamespaceOf(
            ai.mindconnect.user.port.in.UserService userService,
            ai.mindconnect.namespace.port.in.NamespaceService namespaceService) {
        if (userService == null) return user -> Optional.empty();
        return user -> userService.activeNamespace(user)
                .filter(namespace -> namespaceService == null || namespaceService.canAccess(user, namespace));
    }

    public void detach(SseEmitter emitter) {
        Attached detached = attached.remove(emitter);
        if (detached != null) {
            detached.close();
            log.debug("User stream detached — {} open", attached.size());
        }
    }

    /** How many tabs are attached right now — for tests and logs. */
    @TestOnly
    public int subscriberCount() {
        return attached.size();
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Keeps idle connections open and notices the ones that are gone. */
    private void heartbeat() {
        for (SseEmitter emitter : attached.keySet()) {
            try {
                emitter.send(SseEmitter.event().comment("hb"));
            } catch (Exception e) {
                detach(emitter);
            }
        }
    }
}
