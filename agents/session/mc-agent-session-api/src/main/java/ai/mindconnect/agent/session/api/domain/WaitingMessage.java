package ai.mindconnect.agent.session.api.domain;

import java.time.Instant;

/**
 * A message said in a session that no turn has taken up yet: a steering message for a turn
 * underway, or a follow-up that waits for its turn.
 *
 * @param id     what it is withdrawn by; a follow-up's is the id of its turn
 * @param turnId the turn a steering message is for, or the follow-up's own turn
 */
public record WaitingMessage(String id, Kind kind, TurnId turnId, String text, Instant createdAt) {

    /** What a waiting message becomes once it is taken up. */
    public enum Kind {

        /** Taken into its turn between two rounds, before the model is asked again. */
        STEERING,

        /** A turn of its own, run when the turns before it in the session have ended. */
        FOLLOW_UP
    }
}
