package ai.mindconnect.agent.session.port.in;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.WaitingMessage;

/**
 * Turns, without a handle: a turn is started, watched, resumed and
 * cancelled by its id, from any process — the one that started it need not
 * be the one that watches it.
 *
 * <p>Each verb does one thing, and the two that set a turn going come in a waiting and a
 * non-waiting form. {@link #run} and {@link #submit} always start a new turn, whose id the service
 * makes; {@link #resume(TurnId, List)} and {@link #submitResume(TurnId, List)} answer what a waiting turn asks.
 * {@link #run} and {@link #resume(TurnId, List)} wait until the turn stands still and return it as it stands
 * then; {@link #submit} and {@link #submitResume(TurnId, List)} return at once, and what happens
 * is heard by the listener of {@link #submit}. {@link #ask} is {@link #run} for a message in words
 * that gives the answer in words; {@link #steer} says something into a turn underway;
 * {@link #cancel} stops one. A turn keeps its id through every wait for an answer: the answer
 * continues the same turn.
 */
public interface TurnService {

    /**
     * Says {@code message} in the session and returns the answer; a further message in the same
     * session continues the conversation. A turn that ends without an answer — it stops to ask,
     * runs out of output tokens or is cancelled — is not passed off as an empty answer: it is thrown
     * as a {@link TurnNotCompletedException}, whose outcome says which and lists what the turn asks;
     * a turn that failed is thrown as a {@link TurnFailedException}, whose failure says what went
     * wrong. A program whose turns may ask answers on the spot with
     * {@link #ask(SessionId, String, Function)}, or uses {@link #run} to answer later.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session; IllegalArgumentException if it has no agent
     * @throws TurnRefusedException if a guard refuses the message
     */
    default String ask(SessionId sessionId, String message) {
        return run(TurnRequest.text(sessionId, message)).answered().text();
    }

    /**
     * As {@link #ask(SessionId, String)}, with what the turn asks answered on the spot: each time
     * the turn stops to ask, {@code answerer} answers every interruption — a tool that may not run
     * unasked ({@link Interruption#toolApproval()}) or a question to the user — and the turn goes
     * on, until it has an answer. The answerer runs in the calling thread, which waits for it.
     * An answer the turn does not take, so that it still asks the same, is thrown as a
     * {@link TurnNotCompletedException}, as is a turn that runs out of output tokens or is cancelled.
     *
     * @param answerer what to answer to an interruption: {@link InterruptionAnswer#approve},
     *                 {@link InterruptionAnswer#reject}, {@link InterruptionAnswer#text} and the like
     * @throws ai.mindconnect.common.NotFoundException if there is no such session; IllegalArgumentException if it has no agent
     * @throws TurnRefusedException if a guard refuses the message
     */
    default String ask(SessionId sessionId, String message,
                       Function<Interruption, InterruptionAnswer> answerer) {
        return answerUntilStill(run(TurnRequest.text(sessionId, message)), answerer).answered().text();
    }

    /**
     * As {@link #ask(SessionId, String)}, with the answer as a value of {@code answerType}
     * ({@link TurnRequest#withAnswerType}): a record or class of strings, numbers, booleans, enums and
     * lists. A turn that asks is thrown, as {@link #ask(SessionId, String)} throws it.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session; IllegalArgumentException if it has no agent or no schema
     *                                  describes {@code answerType}
     * @throws TurnFailedException if the turn failed, also when it gives no answer that fits the type
     * @throws TurnNotCompletedException as {@link #ask(SessionId, String)} throws it
     * @throws TurnRefusedException if a guard refuses the message
     */
    default <T> T ask(SessionId sessionId, String message, Class<T> answerType) {
        return run(TurnRequest.text(sessionId, message).withAnswerType(answerType)).answer(answerType);
    }

    /**
     * As {@link #ask(SessionId, String, Function)}, with the answer as a value of {@code answerType}
     * ({@link TurnRequest#withAnswerType}): a record or class of strings, numbers, booleans, enums and lists.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session; IllegalArgumentException if it has no agent or no schema
     *                                  describes {@code answerType}
     * @throws TurnFailedException if the turn failed, also when it gives no answer that fits the type
     * @throws TurnNotCompletedException as {@link #ask(SessionId, String, Function)} throws it
     * @throws TurnRefusedException if a guard refuses the message
     */
    default <T> T ask(SessionId sessionId, String message, Class<T> answerType,
                      Function<Interruption, InterruptionAnswer> answerer) {
        return answerUntilStill(run(TurnRequest.text(sessionId, message).withAnswerType(answerType)), answerer)
                .answer(answerType);
    }

    /**
     * Answers each stop of {@code turn} with {@code answerer} until it no longer waits, or still asks
     * the same after an answer: then it is returned as it stands, for its caller to throw.
     */
    private Turn answerUntilStill(Turn turn, Function<Interruption, InterruptionAnswer> answerer) {
        while (turn.waitsForAnswer()) {
            Turn next = resume(turn.id(), turn.interruptions().stream().map(answerer).toList());
            if (next.waitsForAnswer() && next.interruptions().equals(turn.interruptions())) {
                break;
            }
            turn = next;
        }
        return turn;
    }

    /**
     * Starts a new turn with {@code request} and waits until it stands still, as
     * {@link #awaitStandstill(TurnId)} says it: completed, failed, cancelled, or waiting for an
     * answer with nothing of it working any more ({@link Turn#waitsForAnswer()}), which lists all it
     * asks in its interruptions, for {@link #resume(TurnId, List)}. Nobody listens to it ({@link #submit} with
     * {@link TurnListener#NOBODY}). While another turn of the session runs or waits, the new one
     * stands in line behind it and this call waits that long. A request asked for a typed answer
     * ({@link TurnRequest#withAnswerType}) gives it with {@link Turn#answer(Class)}.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such session; IllegalArgumentException if it has no agent
     * @throws TurnRefusedException if a guard refuses the request; no turn exists then
     * @throws IllegalStateException if the waiting thread is interrupted
     */
    default Turn run(TurnRequest request) {
        return awaitStandstill(submit(request, TurnListener.NOBODY));
    }

    /**
     * As {@link #run}, without waiting: accepts the turn and returns at once with its id; the turn
     * runs in the background. Nothing else comes back: how the turn stands, as which
     * agent it runs and how it ended is asked with {@link #findTurn}; what
     * happens in it {@code listener} hears.
     *
     * <p>The listener is in place before the turn is set going and hears it, and the turns under
     * it, to its end, where it is let go, as it is when the runtime is closed: each standstill with a question as
     * {@link TurnListener#onWaiting}, the end once as {@link TurnListener#onEnded}, on a thread of its
     * own after everything the turn said up to that stop. It is told its turn and its place first
     * ({@link TurnListener#onListening}). Listening is of this process: of a turn another process
     * runs a listener hears nothing, its stops included, and a listener does not outlive the
     * process; how such a turn stands is asked with {@link #findTurn} and waited for with
     * {@link #awaitStandstill}, and a session is listened to with {@link SessionService#listen}.
     *
     * <p>The turns of a session run one after the other, in the order they
     * were submitted: a turn submitted while another runs or waits for an
     * answer is a follow-up, and starts once that one has ended. With no
     * turn underway it starts at once.
     *
     * <p>What can be known at once is refused at once: a session or an agent
     * that does not exist is an exception here, not a failed turn later.
     *
     * @param listener who hears the turn; {@link TurnListener#NOBODY} where nobody does
     * @throws ai.mindconnect.agent.session.domain.TurnRefusedException if a guard refuses the
     *         input; its reason is what the user is told, and no listener stays behind
     */
    TurnId submit(TurnRequest request, TurnListener listener);

    /**
     * Hears a turn that exists, as the listener given with {@link #submit} hears the turn it sets
     * going: in place from the moment this returns, told {@link TurnListener#onListening} first, on
     * the caller's thread, then every {@link TurnListener#onEvent} and {@link TurnListener#onDelta} of
     * the turn and of the turns under it, each {@link TurnListener#onWaiting} of the turn and its
     * {@link TurnListener#onEnded}, where it is let go. Nothing said before is told: whoever answers
     * what a turn asks listens first, and misses nothing of how it goes on. Of a turn that has ended
     * nothing more is heard. Listening is of this process, as with {@link #submit}.
     *
     * @return the listener's place: closing it lets go of the listener before the turn's end
     * @throws ai.mindconnect.common.NotFoundException if there is no such turn
     */
    Subscription listen(TurnId turnId, TurnListener listener);

    /**
     * Says {@code content} into a turn that has not ended — text, and images or
     * documents beside it, as {@link #submit} takes them. It is taken up
     * between two rounds — once the tool calls of the model's current answer
     * are done, before the model is asked again — together with every other
     * steering message waiting then. A model call underway is not
     * interrupted, and a turn that waits for an answer takes it up only
     * after it is resumed: the message answers nothing.
     *
     * <p>A message the turn accepted is never lost: a turn that ends before
     * taking it up — cancelled, failed, out of output tokens — hands what
     * still waits for it on as one new turn of the session, behind the
     * follow-ups already in line.
     *
     * @return {@link Steering#TURN_NOT_RUNNING} when the turn has ended and
     *         nothing happened, so the caller can {@link #run} or {@link #submit}
     *         the message as a follow-up instead
     * @throws ai.mindconnect.common.NotFoundException if there is no such turn
     */
    Steering steer(TurnId turnId, List<ContentPart> content);

    /**
     * Says {@code text} into the session's turn that has not ended, as {@link #steer(TurnId, List)} does.
     *
     * @return the turn that took it; empty when no turn was underway
     */
    default Optional<TurnId> steer(SessionId sessionId, String text) {
        return findUnfinishedTurn(sessionId).map(Turn::id)
                .filter(turn -> steer(turn, List.of(ContentPart.text(text))) == Steering.ACCEPTED);
    }

    /**
     * What waits in the session to be taken up, oldest first: the steering
     * messages no round has taken yet, then the follow-ups that have not
     * started.
     */
    List<WaitingMessage> getWaitingMessages(SessionId sessionId);

    /**
     * Takes a waiting message back before it is taken up: a steering
     * message no round has taken, or a follow-up that has not started.
     *
     * @return whether it was withdrawn; {@code false} when it has already
     *         been taken up or started, or is not known
     */
    boolean withdrawMessage(SessionId sessionId, String messageId);

    /**
     * Takes back everything that waits in the session, as {@link #withdrawMessage}
     * does each message; what has already started goes on.
     *
     * @return how many messages were withdrawn
     */
    int withdrawAllMessages(SessionId sessionId);

    /**
     * The turn as it stands now — its status while it runs, the
     * interruptions it came back with, its outcome once it is over. Empty
     * for an id no turn was accepted under.
     */
    Optional<Turn> findTurn(TurnId turnId);

    /**
     * The turn of this session that has not ended: the one that runs, waits
     * for its tools or has come back interrupted. Turns submitted after it
     * stand in line behind it and are not it. Empty when the session is idle.
     *
     * <p>A sub-agent's turn counts in the sub-agent's session, where it runs;
     * in the caller's session it is found through the sessionId.
     */
    Optional<Turn> findUnfinishedTurn(SessionId sessionId);

    /**
     * What the turn has written into its session so far, oldest first — the
     * user's message that opened it, its tool calls and results, its answer.
     * Read from the session, so a turn the queue has forgotten under its
     * retention still has them. A sub-agent's messages are its own turn's, in
     * its own session, and not among these. Empty for a turn that wrote
     * nothing there.
     */
    List<TurnMessage> getMessages(SessionId sessionId, TurnId turnId);

    /**
     * Answers what the turn asks, as {@link #submitResume(TurnId, List)} does, and waits until the
     * turn stands still again ({@link #awaitStandstill(TurnId)}). Interruptions left unanswered stay
     * open, and the turn comes back with them; so does a question whose answer was not delivered —
     * answered first by someone else or the approval time limit, or of another kind than the
     * question — which {@link #submitResume(TurnId, List)} reports and this does not. With no
     * answers nothing is set going, and a turn that stands still already is returned at once.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such turn; IllegalArgumentException for an answer to a call the
     *         turn never had; nothing is delivered then
     * @throws IllegalStateException if the waiting thread is interrupted
     */
    default Turn resume(TurnId turnId, List<InterruptionAnswer> answers) {
        submitResume(turnId, answers);
        return awaitStandstill(turnId);
    }

    /**
     * As {@link #resume(TurnId, List)}, without waiting: answers what waits under one turn — a call of its own,
     * or of a sub-agent it waits for, or, for a sub-agent's turn in the background, that turn's own,
     * whose id its {@code Interruption} names — and
     * the turn goes on in the background as after {@link #submit}. Each answer is kept in the session
     * of the call that asked, beside its question, and that call runs, is refused or gets the answer
     * as its result. Interruptions left unanswered stay open, and the calls beside them go on
     * meanwhile.
     *
     * <p>The rule of an answer, here and for {@link #submitResume(SessionId, List)}:
     * it names its call ({@link InterruptionAnswer#interruptionId()}) and answers what that call
     * asked last — a call that asks a second time, for approval, then the user, is answered under
     * the same id. The first answer to a question counts: whether it still waits is read from the
     * messages of the session that asked when the answer is handed over, and an answer that comes
     * late — someone answered first, the approval time limit rejected the call, its turn has
     * ended — is not delivered. Neither is an answer of another kind than the question: a reply in
     * words to an approval, an approval to a question ({@link InterruptionAnswer#decidesApproval()});
     * the question stays open. An {@link InterruptionAnswer#approveForSession} also approves the
     * other calls of the same tool that wait in the same turn and are not answered here: had they
     * come one call later, they would not have asked.
     *
     * <p>No listener is given with an answer: the turn exists, so whoever wants to hear how it goes
     * on listens first ({@link #listen}, or to the session) and answers then. The listener given
     * with {@link #submit} is still in place and hears it.
     *
     * @param answers answers to interruptions of {@link Turn#interruptions()}, each naming its
     *                {@link InterruptionAnswer#interruptionId()}
     * @return what arrived: the turns that took the answers and go on, in the order they first took
     *         one, and those of {@code answers} that were not delivered, in the order they were
     *         given — see {@link AnswerDelivery}
     * @throws ai.mindconnect.common.NotFoundException if there is no such turn; IllegalArgumentException for an answer to a call the turn
     *         never had; nothing is delivered then
     */
    AnswerDelivery submitResume(TurnId turnId, List<InterruptionAnswer> answers);

    /**
     * What waits for an answer in this session and in every session beneath it — a
     * sub-agent's, also one that runs in the background: the interruptions of their turns that
     * have not ended, each once. Each names the turn to {@link #submitResume(TurnId, List)}
     * with its answer; or {@link #submitResume(SessionId, List)} finds the turns itself.
     */
    List<Interruption> getOpenInterruptions(SessionId sessionId);

    /**
     * Answers what waits in the session tree, as {@link #submitResume(TurnId, List)}
     * does for one turn and by the same rule: each answer goes to the call it names, found under the
     * session's own turn — a call of its own, or of a sub-agent it waits for — else under the turn
     * of a sub-agent in the background. An answer to a call nothing in the tree waits under is not
     * delivered, and no exception.
     *
     * @param answers answers to what waits in the session tree, each naming its
     *                {@link InterruptionAnswer#interruptionId()}
     * @return what arrived, as {@link #submitResume(TurnId, List)} says it — a turn's listener hears
     *         its turn and the turns under it, so the session's own turn is named only where it
     *         waits for the question
     */
    AnswerDelivery submitResume(SessionId sessionId, List<InterruptionAnswer> answers);

    /**
     * {@link #submitResume(SessionId, List)}, then waits until the turn that took the answers stands still
     * again; where no answer was delivered, the session's turn that has not ended comes back as it stands.
     *
     * @throws IllegalStateException if nothing of the session took the answers and no turn of it is unfinished
     */
    default Turn resume(SessionId sessionId, List<InterruptionAnswer> answers) {
        AnswerDelivery delivery = submitResume(sessionId, answers);
        TurnId turn = delivery.turns().stream().findFirst()
                .or(() -> findUnfinishedTurn(sessionId).map(Turn::id))
                .orElseThrow(() -> new IllegalStateException("Nothing waits in session " + sessionId.value()));
        return awaitStandstill(turn);
    }

    /**
     * Waits until the turn stands still — it has ended, or nothing of it works any more and it
     * waits for an answer to what it or a sub-agent it waits for asked ({@link Turn#standsStill()}) —
     * and returns it as it stands then; at once for a turn that stands still already. A turn one
     * call of which asks while others still run does not stand still yet, so what it lists at its
     * standstill is all it asks. A sub-agent in the background that asks is no standstill of this
     * turn, which runs on.
     *
     * <p>Asked of the turn itself, as {@link #findTurn} reads it, and so in any process: a stop made by
     * this process ends the wait as soon as it is told, one made in another process within moments.
     * A standstill someone answers before the wait has seen it is passed over.
     *
     * @throws ai.mindconnect.common.NotFoundException if there is no such turn
     * @throws IllegalStateException    if the waiting thread is interrupted
     */
    Turn awaitStandstill(TurnId turnId);

    /**
     * {@link #awaitStandstill(TurnId)} for at most {@code timeout}.
     *
     * @return the turn at its standstill, or as it stands when the time limit passed first, which
     *         {@link Turn#standsStill()} tells apart
     */
    Turn awaitStandstill(TurnId turnId, Duration timeout);

    /**
     * Where the session and every session beneath it stand right now:
     * {@link SessionStatus#NEEDS_APPROVAL} when something in the tree waits for an approval, else
     * {@link SessionStatus#NEEDS_INPUT} when something waits for another answer — from the moment
     * it is asked, also while something else works — else {@link SessionStatus#BUSY} while anything
     * in the tree works — a turn that runs or stands in line, a message waiting to be taken up, a
     * sub-agent's turn in the background or its answer on its way to the session — else
     * {@link SessionStatus#IDLE}. {@link #awaitIdle(SessionId)} waits until nothing works.
     */
    SessionStatus getSessionStatus(SessionId sessionId);

    /**
     * Waits until the session and every session beneath it no longer work — no turn runs or stands
     * in line, no call runs beside one that asks, no message waits, no sub-agent in the background
     * still works or has its answer on the way; at once for a session that stands so already. What
     * is asked in the tree then is all it asks. What a program calls before it reads the outcome of
     * work it set going, or before it closes the runtime; one whose turns may ask answers and waits
     * again.
     *
     * @return {@link SessionStatus#IDLE} when all is done; {@link SessionStatus#NEEDS_APPROVAL} or
     *         {@link SessionStatus#NEEDS_INPUT} when something waits for an answer, which
     *         {@link #getOpenInterruptions} lists and {@link #submitResume(SessionId, List)} gives
     * @throws IllegalStateException if the waiting thread is interrupted
     */
    SessionStatus awaitIdle(SessionId sessionId);

    /**
     * {@link #awaitIdle(SessionId)} for at most {@code timeout}.
     *
     * @return as {@link #awaitIdle(SessionId)}; {@link SessionStatus#BUSY} when the time limit passed first
     */
    SessionStatus awaitIdle(SessionId sessionId, Duration timeout);

    /**
     * Tells the turn to stop, without waiting; it ends cancelled at the next point it can — what a
     * {@link #run} that waits for it then returns.
     */
    void cancel(TurnId turnId);

    /**
     * Tells the session's turn that has not ended to stop, as {@link #cancel(TurnId)} does.
     *
     * @return the turn told to stop; empty when no turn was underway
     */
    default Optional<TurnId> cancel(SessionId sessionId) {
        Optional<TurnId> unfinished = findUnfinishedTurn(sessionId).map(Turn::id);
        unfinished.ifPresent(this::cancel);
        return unfinished;
    }
}
