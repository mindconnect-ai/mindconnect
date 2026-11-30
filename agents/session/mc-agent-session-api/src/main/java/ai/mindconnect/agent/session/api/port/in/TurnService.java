package ai.mindconnect.agent.session.api.port.in;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.WaitingMessage;

/**
 * Turns, without a handle: a turn is started, watched, resumed and
 * cancelled by its id, from any process — the one that started it need not
 * be the one that watches it.
 */
public interface TurnService {

    /**
     * Accepts the turn and returns at once with its id; the turn runs in the
     * background. Nothing else comes back: how the turn stands, as which
     * agent it runs and how it ended is asked with {@link #find}, what
     * happens in it is followed with {@link #subscribe}.
     *
     * <p>The turns of a session run one after the other, in the order they
     * were submitted: a turn submitted while another runs or waits for an
     * answer is a follow-up, and starts once that one has ended. With no
     * turn underway it starts at once.
     *
     * <p>What can be known at once is refused at once: a session or an agent
     * that does not exist is an exception here, not a failed turn later.
     *
     * @throws ai.mindconnect.agent.session.api.domain.TurnRefusedException if a guard refuses the
     *         input; its reason is what the user is told
     */
    TurnId submit(TurnRequest request);

    /**
     * Says {@code message} into a turn that has not ended. It is taken up
     * between two rounds — once the tool calls of the model's current answer
     * are done, before the model is asked again — together with every other
     * steering message waiting then. A model call underway is not
     * interrupted, and a turn that waits for an answer takes it up only
     * after it is resumed: the message answers nothing.
     *
     * @return whether the message was accepted; {@code false} when the turn
     *         has ended, so the caller can submit it as a follow-up instead
     * @throws IllegalArgumentException if there is no such turn
     */
    boolean steer(TurnId turnId, String message);

    /**
     * What waits in the session to be taken up, oldest first: the steering
     * messages no round has taken yet, then the follow-ups that have not
     * started.
     */
    List<WaitingMessage> waitingMessages(SessionId sessionId);

    /**
     * Takes a waiting message back before it is taken up: a steering
     * message no round has taken, or a follow-up that has not started.
     *
     * @return whether it was withdrawn; {@code false} when it has already
     *         been taken up or started, or is not known
     */
    boolean withdraw(SessionId sessionId, String messageId);

    /**
     * Takes back everything that waits in the session, as {@link #withdraw}
     * does each message; what has already started goes on.
     *
     * @return how many messages were withdrawn
     */
    int withdrawAll(SessionId sessionId);

    /**
     * The turn as it stands now — its status while it runs, the
     * interruptions it came back with, its outcome once it is over. Empty
     * for an id no turn was accepted under.
     */
    Optional<Turn> find(TurnId turnId);

    /**
     * The turn of this session that has not ended: the one that runs, waits
     * for its tools or has come back interrupted. Turns submitted after it
     * stand in line behind it and are not it. Empty when the session is idle.
     *
     * <p>A sub-agent's turn counts in the sub-agent's session, where it runs;
     * in the caller's session it is found through the turn that called it
     * ({@link Turn#parent}).
     */
    Optional<Turn> runningTurn(SessionId sessionId);

    /**
     * What the turn has written into its session so far, oldest first — the
     * user's message that opened it, its tool calls and results, its answer.
     * A sub-agent's messages are its own turn's, in its own session, and
     * not among these. Empty for an id no turn was accepted under.
     */
    List<TurnMessage> messages(TurnId turnId);

    /**
     * Pushes on a turn that came back interrupted: the answered calls run,
     * are refused or get the answer as their result, and the turn goes on in
     * the background as after {@link #submit}. Interruptions left unanswered
     * stay open, and the turn comes back with them again.
     *
     * <p>An answer comes late when the call it answers waits no longer — someone answered
     * first, or the approval time limit rejected it: it is passed over, since the call has its
     * answer.
     *
     * @param answers answers to interruptions of {@link Turn#interruptions()};
     *                one for a call the turn never had is refused
     */
    void resume(TurnId turnId, List<InterruptionAnswer> answers);

    /**
     * What waits for an answer in this session and in every session beneath it — a
     * sub-agent's, also one that runs in the background: the interruptions of their turns that
     * have not ended, each once. Each names the turn to {@link #resume} with its answer.
     */
    List<Interruption> openInterruptions(SessionId sessionId);

    /**
     * Follows the turn, and the turns it starts, until the subscription is
     * closed or the turn is over: the events of its session's stream that
     * belong to it. A listener that comes late is first told what the
     * runtime still keeps of the turn, so subscribing right after
     * {@link #submit} loses nothing; one that comes long after may hear only
     * the rest. That the turn is over it is told in any case, and last, as
     * the turn's own {@code done} or {@code error}. What the turn said is in
     * the session whenever it is asked for.
     *
     * <p>The listener is told on a thread of its own, in the order things
     * happened: a listener that is slow holds up nobody but itself.
     */
    Subscription subscribe(TurnId turnId, SessionEventListener listener);

    /** Tells the turn to stop; it ends cancelled at the next point it can. */
    void cancel(TurnId turnId);
}
