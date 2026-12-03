package ai.mindconnect.agent.session.port.in;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.WaitingMessage;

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
     * happens in it is followed with {@link #follow}.
     *
     * <p>The turns of a session run one after the other, in the order they
     * were submitted: a turn submitted while another runs or waits for an
     * answer is a follow-up, and starts once that one has ended. With no
     * turn underway it starts at once.
     *
     * <p>What can be known at once is refused at once: a session or an agent
     * that does not exist is an exception here, not a failed turn later.
     *
     * @throws ai.mindconnect.agent.session.domain.TurnRefusedException if a guard refuses the
     *         input; its reason is what the user is told
     */
    TurnId submit(TurnRequest request);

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
     *         nothing happened, so the caller can submit the message as a
     *         follow-up instead
     * @throws IllegalArgumentException if there is no such turn
     */
    Steering steer(TurnId turnId, List<ContentPart> content);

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
     * ({@link Turn#parentId}).
     */
    Optional<Turn> unfinishedTurn(SessionId sessionId);

    /**
     * What the turn has written into its session so far, oldest first — the
     * user's message that opened it, its tool calls and results, its answer.
     * Read from the session, so a turn the queue has forgotten under its
     * retention still has them. A sub-agent's messages are its own turn's, in
     * its own session, and not among these. Empty for a turn that wrote
     * nothing there.
     */
    List<TurnMessage> messages(SessionId sessionId, TurnId turnId);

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
     * have not ended, each once. Each names the turn to {@link #resume} with its answer; or
     * {@link #answer(SessionId, List)} finds the turns itself.
     */
    List<Interruption> openInterruptions(SessionId sessionId);

    /**
     * Answers {@link #openInterruptions} of the session tree and pushes on each turn that waits for
     * them, as {@link #resume} does, once with all of its answers: the session's own turn for a
     * question that is one of its — a sub-agent's question it waits for, which it hands down — else
     * the turn that asked, a sub-agent's in the background. Every answer is matched against what
     * waits before any turn is pushed on, so several answers to one turn all reach it. An
     * {@link InterruptionAnswer#approveForSession} also approves the other calls of the same tool
     * that wait in the same turn and are not answered here: had they come one call later, they would
     * not have asked.
     *
     * @param answers answers to what waits in the session tree, each naming its
     *                {@link InterruptionAnswer#interruptionId()}
     * @return the turns that took the answers, to follow — a follow hears its turn and the turns under
     *         it, so the session's own turn is named only where it waits for the question — and the
     *         answers that were not delivered, see {@link AnswerDelivery}
     */
    default AnswerDelivery answer(SessionId sessionId, List<InterruptionAnswer> answers) {
        List<Interruption> open = openInterruptions(sessionId);
        Optional<Turn> unfinished = unfinishedTurn(sessionId);
        Map<TurnId, List<InterruptionAnswer>> byTurn = new LinkedHashMap<>();
        List<InterruptionAnswer> notDelivered = new ArrayList<>();
        Set<String> answered = new HashSet<>();
        for (InterruptionAnswer answer : withSessionApprovals(answers, open)) {
            Optional<Interruption> asked = open.stream()
                    .filter(waiting -> waiting.id().equals(answer.interruptionId()))
                    .findFirst();
            if (asked.isEmpty() || !answered.add(answer.interruptionId())) {
                notDelivered.add(answer);
                continue;
            }
            TurnId waiting = unfinished.filter(turn -> turn.interruptions().contains(asked.get()))
                    .map(Turn::id)
                    .orElse(asked.get().turnId());
            byTurn.computeIfAbsent(waiting, any -> new ArrayList<>()).add(answer);
        }
        byTurn.forEach(this::resume);
        return new AnswerDelivery(List.copyOf(byTurn.keySet()), notDelivered);
    }

    /** The answers, and an approval for each open call an approval for the session covers. */
    private static List<InterruptionAnswer> withSessionApprovals(List<InterruptionAnswer> answers,
                                                                 List<Interruption> open) {
        List<InterruptionAnswer> all = new ArrayList<>(answers);
        Set<String> named = new HashSet<>();
        answers.forEach(answer -> named.add(answer.interruptionId()));
        for (InterruptionAnswer answer : answers) {
            if (!answer.remember()) continue;
            open.stream().filter(asked -> asked.id().equals(answer.interruptionId()) && asked.approvableForSession())
                    .findFirst()
                    .ifPresent(asked -> open.stream()
                            .filter(other -> other.toolApproval().isPresent() && other.approvableForSession()
                                    && other.turnId().equals(asked.turnId())
                                    && other.call().tool().equals(asked.call().tool())
                                    && named.add(other.id()))
                            .forEach(other -> all.add(InterruptionAnswer.approve(other.id()))));
        }
        return all;
    }

    /**
     * {@link #answer(SessionId, List)} for one answer.
     *
     * @return the turn a caller follows from here; empty when nothing waited under the answer's
     *         {@link InterruptionAnswer#interruptionId()} and nothing was delivered
     */
    default Optional<TurnId> answer(SessionId sessionId, InterruptionAnswer answer) {
        return answer(sessionId, List.of(answer)).turns().stream().findFirst();
    }

    /**
     * Follows the turn: it and the turns under it are heard from where the turn last stood still —
     * or, for a turn that has not stood still yet, from its beginning — so a follow set up right
     * after {@link #submit}, {@link #resume} or {@link #answer} misses nothing the turn says, and
     * repeats nothing it said before its last standstill. See {@link TurnFollow}.
     *
     * @throws IllegalArgumentException if there is no such turn
     */
    TurnFollow follow(TurnId turnId, TurnListener listener);

    /**
     * Where the session and every session beneath it stand right now:
     * {@link SessionStatus#NEEDS_APPROVAL} when something in the tree waits for an approval, else
     * {@link SessionStatus#NEEDS_INPUT} when something waits for another answer, else
     * {@link SessionStatus#BUSY} while anything in the tree works — a turn that runs or stands in
     * line, a message waiting to be taken up, a sub-agent's turn in the background or its answer on
     * its way to the session — else {@link SessionStatus#IDLE}.
     */
    SessionStatus sessionStatus(SessionId sessionId);

    /**
     * Completes once {@link #sessionStatus} is no longer {@link SessionStatus#BUSY}: with
     * {@link SessionStatus#IDLE}, or as soon as something in the tree asks
     * ({@link SessionStatus#needsAnswer()}), though work may go on elsewhere in it — at once for a
     * session that stands so already. The future is the caller's to drop: cancelling it lets go of
     * the wait; {@link #awaitIdle} waits with a time limit.
     */
    CompletableFuture<SessionStatus> whenIdle(SessionId sessionId);

    /**
     * Waits until the session and every session beneath it no longer work — no turn runs or stands
     * in line, no message waits, no sub-agent in the background still works or has its answer on
     * the way — until something in the tree asks, or until {@code timeout} has passed. What a
     * program calls before it reads the outcome of work it set going, or before it closes the
     * runtime; one whose turns may ask answers and waits again.
     *
     * @return {@link SessionStatus#IDLE} when all is done; {@link SessionStatus#NEEDS_APPROVAL} or
     *         {@link SessionStatus#NEEDS_INPUT} when something waits for an answer, which
     *         {@link #openInterruptions} lists and {@link #answer} gives; {@link SessionStatus#BUSY}
     *         when the time limit passed first
     */
    default SessionStatus awaitIdle(SessionId sessionId, Duration timeout) {
        CompletableFuture<SessionStatus> idle = whenIdle(sessionId);
        try {
            return idle.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return SessionStatus.BUSY;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the session", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("The wait for the session failed", e.getCause());
        } finally {
            idle.cancel(false);     // lets go of the wait; a completed one stays as it is
        }
    }

    /** Tells the turn to stop; it ends cancelled at the next point it can. */
    void cancel(TurnId turnId);
}
