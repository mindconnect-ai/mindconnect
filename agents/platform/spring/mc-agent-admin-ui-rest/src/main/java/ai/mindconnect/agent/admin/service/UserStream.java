package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.api.service.TaskMonitor;
import ai.mindconnect.agent.admin.ui.shell.TaskMonitorComponent;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.api.service.stream.UserEventFrame;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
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
 * Admin UI shell: the one live stream per browser tab, carrying the task board patches and the
 * user's own session events.
 */
@Component
public class UserStream {

    private static final Logger log = LoggerFactory.getLogger(UserStream.class);

    public static final String CHANNEL_ID = "user-stream";
    public static final String STREAM_URL = "/admin/api/stream";

    private static final long HEARTBEAT_SECONDS = 20;

    private record Attached(Subscription tasks, ai.mindconnect.agent.session.port.in.Subscription events) {
        void close() {
            if (tasks != null) tasks.close();
            events.close();
        }
    }

    private final TaskMonitor taskMonitor;
    private final SessionManagement sessionManagement;
    private final ObjectMapper objectMapper;
    private final Map<SseEmitter, Attached> attached = new ConcurrentHashMap<>();
    private final java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> lastChosenNamespaceOfViewer;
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
                      ObjectProvider<UserService> users,
                      ObjectProvider<NamespaceService> namespaces) {
        this(taskMonitor, sessionManagement, objectMapper, activeNamespaceOf(users.getIfAvailable(),
                namespaces.getIfAvailable()));
    }

    UserStream(Optional<TaskMonitor> taskMonitor, SessionManagement sessionManagement, ObjectMapper objectMapper,
               java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> lastChosenNamespaceOfViewer) {
        this.taskMonitor = taskMonitor.orElse(null);
        this.sessionManagement = sessionManagement;
        this.objectMapper = objectMapper;
        this.lastChosenNamespaceOfViewer = lastChosenNamespaceOfViewer;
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
            }
        }
        attached.clear();
    }

    @TestOnly
    public void attach(SseEmitter emitter, String userId) {
        attach(emitter, userId, null);
    }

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
                ai.mindconnect.agent.scope.Namespace boardNamespace = lastChosenNamespaceOfViewer.apply(viewer)
                        .orElse(attachedIn);
                emitter.send(SseEmitter.event()
                        .id(Long.toString(event.seq()))
                        .name("patch")
                        .data(json(TaskMonitorComponent.livePatch(taskMonitor.seenBy(event.value(), viewer, boardNamespace),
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

    private static java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> activeNamespaceOf(
            UserService userService,
            NamespaceService namespaceService) {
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
