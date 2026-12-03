package ai.mindconnect.agent.session.domain;

/**
 * What goes on in a session and every session beneath it right now — its sub-agents' sessions,
 * also one whose turn runs in the background. One rule, in this order: something in the tree
 * waits for an approval, else for another answer, else something works, else nothing goes on. A
 * question outweighs work that runs elsewhere in the tree, as a turn reads as interrupted while
 * another of its tools still runs: whoever looks at the session is asked first.
 *
 * <p>Derived from the turns in the tree. The names are kept in session metadata by whoever lists
 * sessions, so they stay as they are.
 */
public enum SessionStatus {

    /**
     * Nothing goes on and nothing will by itself: no turn runs or stands in line, no message
     * waits to be taken up, and no sub-agent's answer is still on its way to the session.
     */
    IDLE,

    /** A turn runs, waits for its tools or its turn, a message waits to be taken up, or a sub-agent's answer is on its way. */
    BUSY,

    /** A tool call in the session or a session beneath it waits for an approval. */
    NEEDS_APPROVAL,

    /** The session or a session beneath it asked something else and waits for the answer. */
    NEEDS_INPUT;

    /**
     * Whether something in the tree waits for an answer, of either kind: what waits goes on once
     * the interruptions of {@link ai.mindconnect.agent.session.port.in.TurnService#openInterruptions}
     * are answered.
     */
    public boolean needsAnswer() {
        return this == NEEDS_APPROVAL || this == NEEDS_INPUT;
    }
}
