package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.agent.loop.domain.TurnId;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The chat turns drawn right now — from their beginning to their end, waits
 * for an answer included — keyed by the {@code Sui-Stream-Channel} id, so a
 * reload can find and cancel its turn. Process-local on purpose.
 */
public class RunningTurnStreamRegistry {

    public record Handle(String channelId, TurnId turn, String label, String returnHref,
                         Instant startedAt, Runnable cancel) { }

    private final Map<String, Handle> streams = new ConcurrentHashMap<>();

    public void register(Handle handle) {
        streams.put(handle.channelId(), handle);
    }

    public void deregister(Handle handle) {
        streams.remove(handle.channelId(), handle);
    }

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
