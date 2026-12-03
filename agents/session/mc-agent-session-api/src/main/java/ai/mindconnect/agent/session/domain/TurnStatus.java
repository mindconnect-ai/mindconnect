package ai.mindconnect.agent.session.domain;

/**
 * Where a turn stands. Kept by name with a finished turn and sent with its end, so the names stay
 * as they are. {@link Turn#waitsForAnswer()} is the reader for {@link #INTERRUPTED}.
 */
public enum TurnStatus {

    /** Accepted, not running yet. */
    QUEUED,

    RUNNING,

    /** Stopped to wait for its tools or sub-agents; it goes on by itself when they are done. */
    WAITING,

    /**
     * Stopped because it has to ask: whether a tool may run, something of
     * the user, a human colleague. The turn has come back — nothing more
     * happens until the caller resumes it with answers to its interruptions.
     */
    INTERRUPTED,

    COMPLETED,

    /** Ended without an answer — the output limit, or tool calls in the last call the round cap allowed. */
    INCOMPLETE,

    CANCELLED,

    FAILED;

    /** Whether nothing more will happen in this turn, whatever anyone does. */
    public boolean isFinal() {
        return this == COMPLETED || this == INCOMPLETE || this == CANCELLED || this == FAILED;
    }
}
