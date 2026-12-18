package ai.mindconnect.agent.session.domain;

/**
 * What goes on in a session and every session beneath it right now — its sub-agents' sessions,
 * also one whose turn runs in the background. One rule, in this order: something in the tree
 * waits for an approval, else for another answer, else something in it works, else nothing goes
 * on. A question outweighs work: it shows the moment it is asked, also while other calls or
 * sub-agents still work, and once it is answered and something still works the tree is busy
 * again. A turn still goes on only once nothing of it works: what a tree asks while it works may
 * not yet be all it will ask.
 *
 * <p>Derived from the turns in the tree. The names are kept in session metadata by whoever lists
 * sessions, so they stay as they are.
 *
 * <p>May grow in a minor release: a new constant may join. A {@code switch} over it outside this SDK
 * should have a {@code default} branch, so code compiled against this version keeps working.
 */
public enum SessionStatus {

    /**
     * Nothing goes on and nothing will by itself: no turn runs or stands in line, no message
     * waits to be taken up, and no sub-agent's answer is still on its way to the session.
     */
    IDLE,

    /**
     * Nothing in the tree asks, and a turn runs, waits for its tools or its turn, a message waits
     * to be taken up, or a sub-agent's answer is on its way.
     */
    BUSY,

    /** A tool call in the session or a session beneath it waits for an approval, whether something else works or not. */
    NEEDS_APPROVAL,

    /**
     * No approval is asked, and the session or a session beneath it asked something else and waits
     * for the answer, whether something else works or not.
     */
    NEEDS_INPUT;

    /**
     * Whether something in the tree waits for an answer, of either kind: what waits goes on once
     * the interruptions of {@link ai.mindconnect.agent.session.port.in.TurnService#getOpenInterruptions}
     * are answered.
     */
    public boolean needsAnswer() {
        return this == NEEDS_APPROVAL || this == NEEDS_INPUT;
    }
}
