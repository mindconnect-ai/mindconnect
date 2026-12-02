package ai.mindconnect.agent.session.port.in;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.TurnProgress;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.schema.TypeSchema;

/**
 * Sessions and their turns as one piece a program holds: open a session, say something in it
 * and wait for the answer, and close what runs the turns when done.
 *
 * <p>{@link #start}, {@link #ask}, {@link #resume} and {@link #attach} block until the turn stands
 * still; {@link #followUp} and {@link TurnService#submit} return at once, and so do
 * {@link #submit(SessionId, List, SessionEventListener)} and {@link #submitAnswer}, which subscribe a
 * listener first and hand back a future ({@link SubscribedStart}). The parameters stand in one
 * order: the target — session or turn — then the input, then the listener.
 */
public interface SessionRuntime extends SubscribedStart, AutoCloseable {

    SessionService sessionService();

    TurnService turnService();

    /** Opens a new session with {@code agent}, for a program without users; it is there at once. */
    default Session openSession(AgentDefinition agent) {
        return sessionService().open(SessionSpec.of(agent));
    }

    /** Opens the session {@code spec} describes — its user, directory, parent; see {@link SessionService#open}. */
    default Session openSession(SessionSpec spec) {
        return sessionService().open(spec);
    }

    /**
     * A new session that starts where this one stands and goes on on its own; see {@link SessionService#fork}.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    default Session fork(SessionId sessionId) {
        return sessionService().fork(sessionId);
    }

    /**
     * As {@link #fork}, opened under this session; see {@link SessionService#forkAsChild}.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    default Session forkAsChild(SessionId sessionId) {
        return sessionService().forkAsChild(sessionId);
    }

    /** Hears one session as it happens, until the subscription is closed; see {@link SessionService#subscribe}. */
    default Subscription subscribe(SessionId sessionId, SessionEventListener listener) {
        return sessionService().subscribe(sessionId, listener);
    }

    /**
     * As {@link #subscribe(SessionId, SessionEventListener)}, and every session under this one; see
     * {@link SessionService#subscribeIncludingChildSessions}.
     */
    default Subscription subscribeIncludingChildSessions(SessionId sessionId, SessionEventListener listener) {
        return sessionService().subscribeIncludingChildSessions(sessionId, listener);
    }

    /**
     * The session with this id as it is stored, to continue it — after a restart, where the store
     * keeps sessions durably; the in-memory default only knows what this process opened.
     * {@link SessionService#find} is the way that does not throw.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    default Session session(SessionId sessionId) {
        return sessionService().find(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId.value()));
    }

    /**
     * The session's turn that has not ended yet — one that runs, waits for its tools or waits
     * for an answer — as it stands now; empty when the session is idle.
     */
    default Optional<Turn> unfinishedTurn(SessionId sessionId) {
        return turnService().unfinishedTurn(sessionId);
    }

    /**
     * Waits until the session and every session beneath it no longer work — no turn runs or stands
     * in line, no message waits, no sub-agent in the background still works or has its answer on
     * the way — or until {@code timeout} has passed. What a program calls before it reads the
     * outcome of work it set going, or before it closes the runtime.
     *
     * @return {@link SessionStatus#IDLE} when all is done; {@link SessionStatus#NEEDS_ANSWER} when the
     *         rest waits for an answer, which {@link TurnService#openInterruptions} lists and
     *         {@link TurnService#answer} gives; {@link SessionStatus#BUSY} when the time limit passed first
     * @see TurnService#whenIdle
     */
    default SessionStatus awaitIdle(SessionId sessionId, Duration timeout) {
        CompletableFuture<SessionStatus> idle = turnService().whenIdle(sessionId);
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

    /**
     * Follows a turn that is already under way, as {@link #start} does a new one: its further
     * events go to {@code listener}, and it returns when the turn has ended or waits for an
     * answer — at once for a turn that already stands still.
     *
     * @throws IllegalArgumentException if there is no such turn
     */
    Turn attach(TurnId turnId, SessionEventListener listener);

    /**
     * The messages stored in the session, oldest first: what every turn of it wrote — the user's
     * messages, the tool calls and results, the answers — as the session keeps them. A hook on the
     * model call changes what the model reads, not this.
     */
    List<TurnMessage> messages(SessionId sessionId);

    /**
     * What the model calls of the session's own turns used, in all and per model and day: each
     * round of each turn, as the message it produced records it. Not the calls of its sub-agents,
     * which are in their own sessions ({@link #usageIncludingChildSessions}); not the history a
     * fork started with, which its source's turns wrote; not what the runtime asks on its own,
     * such as a session's title, which writes no message.
     */
    SessionUsage usage(SessionId sessionId);

    /**
     * As {@link #usage}, together with that of every session under this one, however deep: the
     * sessions of its sub-agents and its forks taken as children.
     */
    SessionUsage usageIncludingChildSessions(SessionId sessionId);

    /**
     * Says {@code message} into the turn that runs in the session now: it becomes part of that
     * turn, taken up after the tool calls underway, before the model is asked again. A session runs
     * one turn at a time, so the session names the turn — also from inside a listener of
     * {@link #start}, which has no turn in hand yet. A turn that waits for an answer takes it up
     * once resumed.
     *
     * @return {@code false} when no turn runs in the session, or it ended meanwhile; then
     *         {@link #followUp} is the way
     */
    default boolean steer(SessionId sessionId, String message) {
        return unfinishedTurn(sessionId).map(turn -> turnService().steer(turn.id(), message)).orElse(false);
    }

    /**
     * Queues {@code content} as a turn of its own, the session's next: it starts once the turn
     * underway has ended — at once when none is; unlike a {@linkplain #steer steered} message, the
     * turn underway never reads it. Returns without waiting; {@link #attach} follows it.
     *
     * @throws TurnRefusedException if a guard refuses the message
     */
    default Turn followUp(SessionId sessionId, List<ContentPart> content) {
        TurnId turnId = turnService().submit(new TurnRequest(sessionId, content, Map.of()));
        return turnService().find(turnId).orElseThrow();
    }

    /** As {@link #followUp(SessionId, List)}, for a message that is text only. */
    default Turn followUp(SessionId sessionId, String message) {
        return followUp(sessionId, List.of(new ContentPart.Text(message)));
    }

    /**
     * Says {@code content} in the session — text, and images or documents beside it
     * ({@code ContentPart.Image.of(Path.of("chart.png"))}) — and waits until the turn has ended or stopped to ask —
     * the session's counterpart of a loop's {@code start}. A turn that
     * {@linkplain Turn#waitsForAnswer() waits for an answer} lists what it asks in its
     * interruptions, for {@link #resume}.
     *
     * <p>{@code listener} hears what happens to the turn on the session's stream, in the order it
     * happened: what the loop reports, what the runtime adds and what plugins tell in its session;
     * not what the sub-agents say in their own sessions. Every event it hears has been handed to it
     * before this method returns. {@link SessionEvent#event()}
     * gives an event's typed form, {@link SessionEvent#as} a plugin's.
     *
     * @throws TurnRefusedException if a guard refuses the message; no turn exists then
     */
    Turn start(SessionId sessionId, List<ContentPart> content, SessionEventListener listener);

    /** As {@link #start(SessionId, List, SessionEventListener)}, for a message that is text only. */
    default Turn start(SessionId sessionId, String message, SessionEventListener listener) {
        return start(sessionId, List.of(new ContentPart.Text(message)), listener);
    }

    /**
     * Answers what the turn asked and waits again until it has ended or stops to ask once more;
     * {@code listener} hears what {@link #start} would.
     *
     * @throws IllegalArgumentException if there is no such turn
     */
    Turn resume(TurnId turnId, List<InterruptionAnswer> answers, SessionEventListener listener);

    /**
     * Tells the turn to stop, without waiting; it ends cancelled at the next point it can — what a
     * {@link #start} that blocks on it then returns.
     */
    default void cancel(TurnId turnId) {
        turnService().cancel(turnId);
    }

    /**
     * Hears every event of every session of {@code user} until the subscription is closed: of the
     * sessions open now, of those opened later and of their sub-agents' sessions. Each event names the
     * session it happened in. Told from now on, on a thread of its own, in the order things happened;
     * a listener in another process hears nothing. One session alone is
     * {@link #subscribe(SessionId, SessionEventListener)}.
     */
    Subscription subscribe(UserId user, SessionEventListener listener);

    /** As {@link #start(SessionId, String, SessionEventListener)}, for a program that reads the answer when the turn is over. */
    default Turn start(SessionId sessionId, String message) {
        return start(sessionId, message, event -> { });
    }

    /** As {@link #start(SessionId, List, SessionEventListener)}, for a program that reads the answer when the turn is over. */
    default Turn start(SessionId sessionId, List<ContentPart> content) {
        return start(sessionId, content, event -> { });
    }

    /** As {@link #resume(TurnId, List, SessionEventListener)}, nobody watching. */
    default Turn resume(TurnId turnId, InterruptionAnswer... answers) {
        return resume(turnId, List.of(answers), event -> { });
    }

    /**
     * Says {@code content} in the session and returns the answer; a further message in the same
     * session continues the conversation. A turn that ends without an answer — it stops to ask,
     * reaches the round cap or is cancelled — is not passed off as an empty answer: it is thrown
     * as the {@link TurnNotCompletedException} the loop's own {@code ask} throws, whose outcome
     * says which and lists what the turn asks; a turn that failed is thrown as a
     * {@link TurnFailedException}, whose failure says what went wrong in a form the caller can act
     * on — a rate limit to wait out, a model that is not configured. A program whose turns may ask uses
     * {@link #start(SessionId, String)} and {@link #resume(TurnId, InterruptionAnswer...)}.
     *
     * @throws TurnRefusedException if a guard refuses the message
     */
    default String ask(SessionId sessionId, List<ContentPart> content) {
        return answered(start(sessionId, content, event -> { })).text();
    }

    /** As {@link #ask(SessionId, List)}, for a message that is text only. */
    default String ask(SessionId sessionId, String message) {
        return ask(sessionId, List.of(new ContentPart.Text(message)));
    }

    /**
     * As {@link #ask(SessionId, List)}, with the answer as a value of {@code answerType} — a record or a
     * simple class of strings, numbers, booleans, enums and lists ({@link TypeSchema}). The turn is offered
     * the {@link TurnHistory#ANSWER_TOOL}, whose parameters are the type's schema, and gives its answer by
     * calling it; tools and sub-agents work before that as in any turn. Arguments that do not fit the schema
     * are handed back to the model as the call's error, and a turn that answers in plain text is reminded
     * once. The answer is stored as the turn's final message, as JSON text, so the session goes on as after
     * any other turn.
     *
     * @throws TurnNotCompletedException as {@link #ask(SessionId, List)} does, also for a turn that waits for an
     *                                   approval: what {@link #resume} then returns carries the answer as text
     * @throws TurnFailedException       as {@link #ask(SessionId, List)} does, and of kind
     *                                   {@link TurnFailure.Kind#ANSWER_NOT_GIVEN} when the turn ended without an
     *                                   answer that fits, the reminder notwithstanding
     * @throws TurnRefusedException      if a guard refuses the message
     * @throws IllegalArgumentException  for a type no schema describes
     */
    default <T> T ask(SessionId sessionId, List<ContentPart> content, Class<T> answerType) {
        Map<String, Object> answerSchema = Map.of(TurnHistory.ANSWER_SCHEMA, TypeSchema.of(answerType).schema().toMap());
        Turn turn = answered(attach(turnService().submit(new TurnRequest(sessionId, content, answerSchema)),
                event -> { }));
        return TurnHistory.answer(turnService().messages(turn.id()), turn.id().value(), answerType);
    }

    /** As {@link #ask(SessionId, List, Class)}, for a message that is text only. */
    default <T> T ask(SessionId sessionId, String message, Class<T> answerType) {
        return ask(sessionId, List.of(new ContentPart.Text(message)), answerType);
    }

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();

    /** The turn, once it is known to have ended with an answer; how it did not, thrown as {@link #ask} says. */
    private Turn answered(Turn turn) {
        if (turn.failure().isPresent()) {
            throw new TurnFailedException(turn.failure().get(), null);
        }
        if (turn.status() != TurnStatus.COMPLETED) {
            throw new TurnNotCompletedException(outcomeOf(turn));
        }
        return turn;
    }

    /**
     * A waiting turn's outcome names what it asks, also where the runtime has recorded none yet — a
     * parked turn keeps no outcome, so its rounds and usage are counted from what it wrote; a turn
     * cancelled while its model was asked has recorded none either.
     */
    private TurnOutcome outcomeOf(Turn turn) {
        if (!turn.waitsForAnswer()) {
            return turn.outcome().orElseGet(() -> TurnOutcome.cancelled(Usage.ZERO, 0));
        }
        TurnProgress soFar = TurnProgress.of(turnService().messages(turn.id()));
        return TurnOutcome.waiting(
                turn.interruptions().stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                turn.interruptions(), soFar.usage(), soFar.modelRounds());
    }
}
