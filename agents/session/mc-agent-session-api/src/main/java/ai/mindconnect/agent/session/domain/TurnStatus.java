package ai.mindconnect.agent.session.domain;

/**
 * Where a turn stands. Kept by name with a finished turn and sent with its end, so the names stay
 * as they are. {@link Turn#waitsForAnswer()} is the reader for {@link #INTERRUPTED}.
 *
 * <p>May grow in a minor release: a new constant may join. A {@code switch} over it outside this SDK
 * should have a {@code default} branch, so code compiled against this version keeps working.
 */
public enum TurnStatus {

    /** Accepted, not running yet. */
    QUEUED,

    RUNNING,

    /**
     * Waits for its tools or sub-agents, at least one of which still works. A call beside them may
     * ask already — the turn lists the question — but the turn asks and works then, and reads as
     * waiting until nothing of it works any more.
     */
    WAITING,

    /**
     * Stands still with something to ask: whether a tool may run, something of the user, a human
     * colleague. Read once nothing of the turn works any more — every call of it, and of the
     * sub-agent turns it waits for, has ended or asks — and for as long as that holds, so what it
     * lists then is all it asks. Each answer lets its call go on at once, and the turn works
     * again; it asks the model again once every call is done.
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
