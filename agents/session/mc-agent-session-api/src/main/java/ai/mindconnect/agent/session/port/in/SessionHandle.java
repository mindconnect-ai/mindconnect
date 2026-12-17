package ai.mindconnect.agent.session.port.in;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.common.Facade;

/**
 * One open session, held by a program: its turns are asked and streamed here without naming the
 * session each time. Every method hands on to the {@link TurnService} or the {@link SessionService}
 * of the runtime that opened it ({@link SessionRuntime#openSession}); a turn is held as a
 * {@link TurnHandle} it hands out. Closing lets go of every listener put on the session or on one of
 * its turns here, the session itself stays. Closing the runtime closes the handle.
 * A closed handle does nothing more: each method that works in the session throws
 * {@link IllegalStateException}, all but {@link #close}, {@link #sessionId} and {@link #getSession}.
 *
 * <p>The runtime makes it; a program only holds it.
 */
@Facade
public interface SessionHandle extends AutoCloseable {

    /**
     * As {@link TurnService#ask(SessionId, String)}, in this session: says {@code question} and returns
     * the answer; a turn that asks or fails is thrown as that says.
     */
    String ask(String question);

    /** As {@link TurnService#ask(SessionId, String, Class)}, in this session. */
    <T> T ask(String question, Class<T> answerType);

    /** As {@link TurnService#ask(SessionId, String, Function)}, in this session. */
    String ask(String question, Function<Interruption, InterruptionAnswer> answerer);

    /** As {@link TurnService#ask(SessionId, String, Class, Function)}, in this session. */
    <T> T ask(String question, Class<T> answerType, Function<Interruption, InterruptionAnswer> answerer);

    /**
     * As {@link TurnService#run}, in this session: the turn runs and is returned once it stands still —
     * with its answer, or with what it asks in its interruptions.
     */
    Turn run(SessionTurnRequest request);

    /**
     * As {@link TurnService#submit}, in this session: the turn is set going and {@code listener} hears
     * it as it happens, its {@link TurnListener#onDelta pieces} included; returns at once with the handle
     * on the turn.
     */
    TurnHandle submit(SessionTurnRequest request, TurnListener listener);

    /** As {@link TurnService#submitResume(SessionId, List)}: answers what waits in this session's tree. */
    AnswerDelivery submitResume(List<InterruptionAnswer> answers);

    /**
     * Answers what waits in this session's tree, as {@link #submitResume} does, and waits until the
     * turn that took the answers stands still again ({@link TurnService#awaitStandstill(TurnId)}):
     * ended, or waiting again for what it or a sub-agent asks. That is the session's own turn, or a
     * sub-agent's in the background that asked; where no answer was delivered, the session's turn
     * that has not ended comes back as it stands.
     *
     * @throws IllegalStateException if nothing of this session took the answers and no turn of it is
     *                               unfinished, or the waiting thread is interrupted
     */
    Turn resume(List<InterruptionAnswer> answers);

    /**
     * A handle on a turn of this session or of a session beneath it, such as a sub-agent's, as
     * {@link TurnService#findTurn} finds it; empty for an unknown id and for a turn of any other
     * session. {@link TurnHandle#getTurn()} reads how it stands.
     */
    Optional<TurnHandle> findTurn(TurnId turnId);

    /**
     * A handle on the turn of this session that has not ended, as {@link TurnService#findUnfinishedTurn}
     * finds it: the one that runs, waits for its tools or has come back interrupted, not one that stands
     * in line behind it. Empty when the session is idle.
     */
    Optional<TurnHandle> findUnfinishedTurn();

    /** As {@link TurnService#getOpenInterruptions}: what waits for an answer in this session's tree. */
    List<Interruption> getOpenInterruptions();

    /** As {@link TurnService#getWaitingMessages}: what waits in this session to be taken up, oldest first. */
    List<WaitingMessage> getWaitingMessages();

    /**
     * As {@link TurnService#withdrawMessage}: takes a waiting message of this session back before it is
     * taken up.
     *
     * @return whether it was withdrawn
     */
    boolean withdrawMessage(String messageId);

    /**
     * As {@link TurnService#withdrawAllMessages}: takes back everything that waits in this session; what has
     * already started goes on.
     *
     * @return how many messages were withdrawn
     */
    int withdrawAllMessages();

    /** The sessions this session's agent opened for its sub-agents, as {@link SessionService#getSubAgentSessions} lists them. */
    List<Session> getSubAgentSessions();

    /**
     * Tells the turn of this session that has not ended to stop, without waiting; it ends cancelled at
     * the next point it can.
     *
     * @return the turn told to stop; empty when no turn was underway
     */
    Optional<TurnId> cancel();

    /**
     * Says {@code text} into the turn of this session that has not ended, as {@link TurnService#steer}
     * does; the turn takes it up before the model is asked again.
     *
     * @return the turn that took the message; empty when no turn was underway, so the caller can
     *         {@link #ask(String) ask} or {@link #submit} it as a new turn instead
     */
    Optional<TurnId> steer(String text);

    /**
     * As {@link TurnService#awaitIdle(SessionId)}: waits until nothing runs in this session's tree or
     * something waits for an answer.
     */
    SessionStatus awaitIdle();

    /**
     * As {@link TurnService#awaitIdle(SessionId, Duration)}: {@link #awaitIdle()} for at most
     * {@code timeout}; {@link SessionStatus#BUSY} when the time limit passed first.
     */
    SessionStatus awaitIdle(Duration timeout);

    /** What was said in this session, as {@link SessionService#getMessages} reads it. */
    List<TurnMessage> getMessages();

    /**
     * Hears this session and every session beneath it, as {@link SessionService#listen} says, until the
     * subscription or the handle is closed. The runtime holds the handle while a listener put here or on
     * a {@link TurnHandle} is in place, to close it with itself; a handle that listens to nothing leaves
     * nothing behind and needs no {@link #close}.
     */
    Subscription listen(SessionListener sessionListener);

    /**
     * A handle on a new session that starts where this one stands, as
     * {@code openSession(SessionSpec.forkOf(getSession()))} opens it ({@link SessionSpec#forkOf}): held by
     * the runtime like this one, and on its own from then on.
     */
    SessionHandle fork();

    /** Lets go of every listener put on the session here; a second close does nothing. */
    @Override
    void close();

    /** The id of the session, as it was opened; works on a closed handle too. */
    SessionId sessionId();

    /**
     * The session as it stands now, read from the {@link SessionService} — a rename or another agent
     * included; works on a closed handle too.
     *
     * @throws ai.mindconnect.common.NotFoundException if the session no longer exists, such as after it was deleted
     */
    Session getSession();
}
