package ai.mindconnect.agent.session.domain;

/**
 * Where a turn stands. Kept by name with a finished turn and sent with its end, so the names stay
 * as they are. {@link Turn#waitsForAnswer()} is the reader for {@link #INTERRUPTED}.
 */
public enum TurnStatus {

    /** Accepted, not running yet. */
    QUEUED,

    RUNNING,

    /**
     * Waits for its tools or sub-agents, none of which asks anything; it goes on by itself when
     * they are done.
     */
    WAITING,

    /**
     * Has something to ask: whether a tool may run, something of the user, a human colleague.
     * Read as soon as one of its calls, or of a sub-agent it waits for, asks, and for as long as
     * a question is open — also while the calls beside the asking one run on, which may ask too.
     * Each answer lets its call go on at once; the turn asks the model again once every call is
     * done.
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
