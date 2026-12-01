package ai.mindconnect.agent.management.domain;

import java.time.Instant;
import java.util.OptionalInt;
import java.util.OptionalLong;

import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;

/**
 * A message of a session as it is stored: what a turn wrote, and what the
 * store knows about it beyond that.
 *
 * @param sequence       where it stands in the session, counted from 1 —
 *                       what "everything from here on" is said with
 * @param message        its kind, content, tool calls and metadata, as the
 *                       runtime wrote them
 * @param durationMillis how long producing it took; empty where
 *                       nothing was measured
 * @param tokens         what it takes of a model's context; empty
 *                       where it was not counted
 */
public record ManagedMessage(
        String id,
        long sequence,
        Instant sentAt,
        TurnMessage message,
        OptionalLong durationMillis,
        OptionalInt tokens
) {

    /**
     * The message as the session store keeps it. A store keeps no token count of a message; its
     * duration is the one the runtime wrote with a tool's result ({@code durationMs}), empty for
     * every other message.
     */
    public static ManagedMessage of(StoredMessage stored) {
        return new ManagedMessage(stored.message().id(), stored.sequence(), stored.storedAt(),
                stored.message(), durationOf(stored.message()), OptionalInt.empty());
    }

    private static OptionalLong durationOf(TurnMessage message) {
        return message.metadata().get("durationMs") instanceof Number measured
                ? OptionalLong.of(measured.longValue())
                : OptionalLong.empty();
    }
}
