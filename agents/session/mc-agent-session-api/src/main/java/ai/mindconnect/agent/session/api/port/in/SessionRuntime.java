package ai.mindconnect.agent.session.api.port.in;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.TurnStatus;

/**
 * Sessions and their turns as one piece a program holds: open a session, say something in it
 * and wait for the answer, and close what runs the turns when done. {@code SessionRuntimeBuilder}
 * of {@code mc-agent-session-builder} puts one together in the process.
 *
 * <p>{@link #start}, {@link #resume} and {@link #attach} wait for the turn, which is the implementation's
 * business: how it learns that a turn stands still depends on what runs the turns. Everything
 * else here only connects the two services.
 */
public interface SessionRuntime extends AutoCloseable {

    SessionService sessionService();

    TurnService turnService();

    /** Opens a new session with {@code agent}, for a program without users; it is there at once. */
    default Session openSession(AgentDefinition agent) {
        return sessionService().open(SessionSpec.of(agent));
    }

    /**
     * The session as it is stored, to continue it — after a restart, where the store keeps
     * sessions durably; the in-memory default only knows what this process opened.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    default Session resumeSession(SessionId sessionId) {
        return sessionService().find(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId.value()));
    }

    /**
     * The session's turn that has not ended yet — one that runs, waits for its tools or waits
     * for an answer — as it stands now; empty when the session is idle.
     */
    default Optional<Turn> unfinishedTurn(Session session) {
        return turnService().runningTurn(session.id());
    }

    /**
     * Follows a turn that is already under way, as {@link #start} does a new one: its further
     * events go to {@code listener}, and it returns when the turn has ended or waits for an
     * answer — at once for a turn that already stands still.
     */
    Turn attach(Turn turn, TurnEventListener listener);

    /**
     * Says {@code message} into the running turn; it is taken up after the tool calls underway,
     * before the model is asked again. A turn that waits for an answer takes it up once resumed.
     *
     * @return {@code false} when the turn has already ended; then {@link #followUp} is the way
     */
    default boolean steer(Turn turn, String message) {
        return turnService().steer(turn.id(), message);
    }

    /**
     * Queues {@code message} as the session's next turn, which starts once the turn underway has
     * ended — at once when none is. Returns without waiting; {@link #attach} follows it.
     */
    default Turn followUp(Session session, String message) {
        TurnId turnId = turnService().submit(TurnRequest.text(session.id(), message));
        return turnService().find(turnId).orElseThrow();
    }

    /**
     * Says {@code message} in the session and waits until the turn has ended or stopped to ask —
     * the session's counterpart of a loop's {@code start}. What the turn reports on the way goes to
     * {@code events}; a turn that {@linkplain Turn#waitsForAnswer() waits for an answer} lists what
     * it asks in its interruptions, for {@link #resume}.
     */
    Turn start(Session session, String message, TurnEventListener listener);

    /** Answers what the turn asked and waits again until it has ended or stops to ask once more. */
    Turn resume(Turn turn, TurnEventListener listener, List<InterruptionAnswer> answer);

    /** As {@link #start(Session, String, TurnEventListener)}, for a program that reads the answer when the turn is over. */
    default Turn start(Session session, String message) {
        return start(session, message, event -> { });
    }

    /** As {@link #resume(Turn, TurnEventListener, List)}, nobody watching. */
    default Turn resume(Turn turn, InterruptionAnswer... answer) {
        return resume(turn, event -> { }, List.of(answer));
    }

    /**
     * Says {@code message} in the session and returns the answer; a further message in the same
     * session continues the conversation. A turn that ends without an answer — it stops to ask,
     * reaches the round cap or is cancelled — is not passed off as an empty answer: it is thrown
     * as the {@link TurnNotCompletedException} the loop's own {@code ask} throws, whose outcome
     * says which and lists what the turn asks; a turn that failed is thrown as an
     * {@link IllegalStateException} with its error. A program whose turns may ask uses
     * {@link #start(Session, String)} and {@link #resume(Turn, InterruptionAnswer...)}.
     */
    default String ask(Session session, String message) {
        Turn turn = start(session, message);
        if (turn.status() == TurnStatus.FAILED) {
            throw new IllegalStateException("The turn failed: " + turn.error());
        }
        if (turn.status() != TurnStatus.COMPLETED) {
            throw new TurnNotCompletedException(outcomeOf(turn));
        }
        return turn.outcome().text();
    }

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();

    /** A waiting turn's outcome names what it asks, also where the runtime has recorded none yet. */
    private static TurnOutcome outcomeOf(Turn turn) {
        if (!turn.waitsForAnswer()) {
            return turn.outcome();
        }
        TurnOutcome recorded = turn.outcome();
        return TurnOutcome.waiting(
                turn.interruptions().stream().map(Interruption::id).collect(Collectors.toUnmodifiableSet()),
                turn.interruptions(),
                recorded == null ? Usage.ZERO : recorded.usage(),
                recorded == null ? 0 : recorded.rounds());
    }
}
