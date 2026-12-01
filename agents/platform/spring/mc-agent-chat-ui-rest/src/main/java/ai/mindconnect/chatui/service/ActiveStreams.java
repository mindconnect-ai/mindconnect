package ai.mindconnect.chatui.service;

import ai.mindconnect.llm.model.domain.Cancellation;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The chat turns running right now, keyed by the {@code Sui-Stream-Channel}
 * id, so a reload can find and cancel its turn. Process-local on purpose.
 */
@Component
public class ActiveStreams {

    /**
     * One live stream.
     *
     * @param channelId  client-facing stream id; same as the
     *                   {@code Sui-Stream-Channel} response header.
     * @param label      human-readable label (used by status toasts).
     * @param returnHref URL that re-renders the page that started the
     *                   stream, the status toast's click target.
     * @param startedAt  registration time, for "running since" displays.
     * @param cancel     callback invoked by {@link #cancel(String)}, e.g.
     *                   {@code () -> sessionTurns.cancel(sessionId)}.
     */
    public record Handle(String channelId, String label, String returnHref,
                         Instant startedAt, Runnable cancel, StreamBus bus) { }

    private final Map<String, Handle> streams = new ConcurrentHashMap<>();

    /** Registers or replaces: a stale entry from a crashed run must not block a re-attempt. */
    public void register(Handle handle) {
        streams.put(handle.channelId(), handle);
    }

    /** Registers only when nothing streams on the channel yet; whether it did. */
    public boolean registerIfAbsent(Handle handle) {
        return streams.putIfAbsent(handle.channelId(), handle) == null;
    }

    /** Only this handle: a turn that ends must not take the entry of a newer one with it. */
    public void deregister(Handle handle) {
        streams.remove(handle.channelId(), handle);
    }

    /**
     * Cooperative: the stream ends and deregisters itself later.
     *
     * @return {@code false} when the stream was not registered
     */
    public boolean cancel(String channelId) {
        Handle h = streams.get(channelId);
        if (h == null) return false;
        try { h.cancel().run(); } catch (Exception ignore) {}
        return true;
    }

    public Optional<Handle> findHandle(String channelId) {
        return Optional.ofNullable(streams.get(channelId));
    }

    public Collection<Handle> snapshot() {
        return streams.values();
    }
}
