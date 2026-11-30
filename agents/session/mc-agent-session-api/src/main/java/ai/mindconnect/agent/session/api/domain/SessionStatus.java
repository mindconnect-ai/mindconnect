package ai.mindconnect.agent.session.api.domain;

/**
 * What goes on in a session and every session beneath it right now — its sub-agents' sessions,
 * also one whose turn runs in the background — for a program that waits until the work it set
 * going is over. A session that waits for an answer is not working, and not done either: nothing
 * more happens in it until somebody answers.
 *
 * <p>Derived from the {@link TurnStatus} of the turns in the tree, and the ground of management's
 * session status, which tells {@link #NEEDS_ANSWER} apart by the kind of question; the whole
 * mapping is told on {@code TurnOutcome.Status}.
 */
public enum SessionStatus {

    /**
     * Nothing goes on and nothing will by itself: no turn runs or stands in line, no message
     * waits to be taken up, and no sub-agent's answer is still on its way to the session.
     */
    IDLE,

    /** A turn runs, waits for its tools or its turn, a message waits to be taken up, or a sub-agent's answer is on its way. */
    BUSY,

    /**
     * Something in the session tree waits for an answer, and nothing else goes on: the work goes on
     * once the interruptions of {@link ai.mindconnect.agent.session.api.port.in.TurnService#openInterruptions}
     * are answered.
     */
    NEEDS_ANSWER
}
