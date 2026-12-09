package ai.mindconnect.agent.session.domain;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;

/**
 * A piece of what the model writes, told while it writes: of its answer or of its readable
 * reasoning. Only for showing a message as it grows — the whole message follows as a
 * {@link TurnEvent} ({@code message}), so whoever does not hear the pieces misses nothing.
 *
 * @param sessionId    the session of the turn — a sub-agent's own for what a sub-agent writes
 * @param parentTurnId the turn that started this one; empty for a turn that was submitted
 */
public record TurnDelta(Kind kind, SessionId sessionId, TurnId turnId, Optional<TurnId> parentTurnId, String text) {

    /** What the piece is a piece of. */
    public enum Kind {
        /** The answer text. */
        TEXT,
        /** The model's readable reasoning; for showing, never fed back to the model. */
        THINKING
    }

    /** Whether the piece belongs to a turn another turn started — what a sub-agent writes. */
    public boolean ofSubAgent() {
        return parentTurnId.isPresent();
    }
}
