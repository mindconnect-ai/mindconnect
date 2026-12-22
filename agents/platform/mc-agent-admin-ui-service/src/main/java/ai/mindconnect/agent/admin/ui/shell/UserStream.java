package ai.mindconnect.agent.admin.ui.shell;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import ai.mindconnect.agent.ui.shared.LivePage;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.agent.ui.shared.LiveSubscription;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Admin UI shell: the one live stream per browser tab. Whatever keeps a page up to date takes part in it: every
 * participant is attached when a page opens the stream and let go when the page closes it. The stream itself knows
 * the wire only, the heartbeat and the end of a page it failed for.
 */
public class UserStream implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(UserStream.class);

    public static final String CHANNEL_ID = "user-stream";

    public static final String STREAM_URL = "/admin/stream";

    private static final long HEARTBEAT_SECONDS = 20;

    private final Supplier<List<LiveParticipant>> participants;
    private final ObjectMapper objectMapper;
    private final Map<UiEventSink, List<LiveSubscription>> attached = new ConcurrentHashMap<>();
    private final ScheduledExecutorService pulse = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("user-stream-heartbeat").daemon(true).inheritInheritableThreadLocals(false).factory());

    public UserStream(Supplier<List<LiveParticipant>> participants, ObjectMapper objectMapper) {
        this.participants = participants;
        this.objectMapper = objectMapper;
        pulse.scheduleWithFixedDelay(this::heartbeat, HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    @Override
    public void close() {
        pulse.shutdownNow();
        for (var entry : attached.entrySet()) {
            entry.getValue().forEach(LiveSubscription::close);
            entry.getKey().close();
        }
        attached.clear();
    }

    public void attach(UiEventSink sink, LiveRequest request) {
        sink.heartbeat();
        LivePage page = new LivePage() {
            @Override
            public void patch(UiPatch patch) {
                send(UiEventSink.PATCH_EVENT, patch);
            }

            @Override
            public void send(String channel, Object value) {
                try {
                    sink.send(channel, json(value));
                } catch (RuntimeException e) {
                    end(e);
                }
            }

            @Override
            public void end(RuntimeException failure) {
                UserStream.this.end(sink, failure);
            }
        };
        List<LiveSubscription> subscriptions = participants.get().stream()
                .map(participant -> participant.attach(request, page))
                .toList();
        List<LiveSubscription> previous = attached.put(sink, subscriptions);
        if (previous != null) previous.forEach(LiveSubscription::close);
        sink.onClose(() -> detach(sink));
        log.debug("User stream attached for {} — {} open", request.user().value(), attached.size());
    }

    public void detach(UiEventSink sink) {
        List<LiveSubscription> detached = attached.remove(sink);
        if (detached != null) {
            detached.forEach(LiveSubscription::close);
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
        for (UiEventSink sink : attached.keySet()) {
            try {
                sink.heartbeat();
            } catch (RuntimeException e) {
                end(sink, e);
            }
        }
    }

    /** A page the stream failed for: closed, so the browser sees the stream end and reconnects (a sink that lost its client does not throw). */
    private void end(UiEventSink sink, RuntimeException failure) {
        log.warn("User stream ended after a failure: {}", failure.toString(), failure);
        detach(sink);
        sink.close();
    }
}
