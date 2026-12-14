package ai.mindconnect.agent.admin.ui.shell;

import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.ui.endpoint.UiEventSink;

/**
 * Admin UI shell: the one live stream per browser tab, carrying the task board patches and the
 * user's own session events as the browser's scripts read them.
 */
public class UserStream implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(UserStream.class);

    public static final String CHANNEL_ID = "user-stream";
    public static final String STREAM_URL = "/admin/stream";

    private static final long HEARTBEAT_SECONDS = 20;

    record SessionEvent(String type, String sessionId, String status, String title, String agentId,
                        String sessionType) {

        static SessionEvent of(SessionLifecycleEvent event) {
            String session = event.sessionId().value();
            return switch (event) {
                case SessionLifecycleEvent.Opened opened -> new SessionEvent("session_started", session, null, null,
                        opened.session().metadata().get(ManagedSession.AGENT_ID) instanceof String agentId
                                ? agentId : null,
                        String.valueOf(opened.session().metadata().getOrDefault(ManagedSession.TYPE,
                                ManagedSession.CHAT)));
                case SessionLifecycleEvent.Renamed renamed ->
                        new SessionEvent("session_titled", session, null, renamed.title(), null, null);
                case SessionLifecycleEvent.StatusChanged changed ->
                        new SessionEvent("session_status", session, changed.status().name(), null, null, null);
                case SessionLifecycleEvent.Deleted deleted ->
                        new SessionEvent("session_deleted", session, null, null, null, null);
            };
        }
    }

    private record Attached(Subscription taskSubscription,
                            ai.mindconnect.agent.session.port.in.Subscription sessionSubscription) {
        void close() {
            if (taskSubscription != null) taskSubscription.close();
            sessionSubscription.close();
        }
    }

    private final TaskMonitor taskMonitor;
    private final SessionManagement sessionManagement;
    private final ObjectMapper objectMapper;
    private final Map<UiEventSink, Attached> attached = new ConcurrentHashMap<>();
    private final Function<UserId, Optional<Namespace>> lastChosenNamespaceOfViewer;
    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "user-stream-heartbeat");
        t.setDaemon(true);
        return t;
    });

    public UserStream(TaskMonitor taskMonitor, SessionManagement sessionManagement, ObjectMapper objectMapper,
                      Function<UserId, Optional<Namespace>> lastChosenNamespaceOfViewer) {
        this.taskMonitor = taskMonitor;
        this.sessionManagement = sessionManagement;
        this.objectMapper = objectMapper;
        this.lastChosenNamespaceOfViewer = lastChosenNamespaceOfViewer;
        pulse.scheduleWithFixedDelay(this::heartbeat, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        pulse.shutdownNow();
        for (var entry : attached.entrySet()) {
            entry.getValue().close();
            entry.getKey().close();
        }
        attached.clear();
    }

    @TestOnly
    public void attach(UiEventSink page, String userId) {
        attach(page, userId, null);
    }

    public void attach(UiEventSink page, String userId, Namespace attachedIn) {
        page.heartbeat();
        UserId viewer = UserId.of(userId);
        Subscription taskSubscription = taskMonitor == null ? null : taskMonitor.subscribe(event -> {
            try {
                Namespace boardNamespace = lastChosenNamespaceOfViewer.apply(viewer).orElse(attachedIn);
                page.send(UiEventSink.PATCH_EVENT, event.seq(), json(TaskMonitorComponent.livePatch(
                        taskMonitor.seenBy(event.value(), viewer, boardNamespace), userId)));
            } catch (Exception e) {
                detach(page);
            }
        });
        var sessionSubscription = sessionManagement.listen(viewer, event -> {
            try {
                page.send("user", json(SessionEvent.of(event)));
            } catch (Exception e) {
                detach(page);
            }
        });
        Attached previous = attached.put(page, new Attached(taskSubscription, sessionSubscription));
        if (previous != null) previous.close();
        page.onClose(() -> detach(page));
        log.debug("User stream attached for {} — {} open", userId, attached.size());
    }

    public void detach(UiEventSink page) {
        Attached detached = attached.remove(page);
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
        for (UiEventSink page : attached.keySet()) {
            try {
                page.heartbeat();
            } catch (Exception e) {
                detach(page);
            }
        }
    }
}
