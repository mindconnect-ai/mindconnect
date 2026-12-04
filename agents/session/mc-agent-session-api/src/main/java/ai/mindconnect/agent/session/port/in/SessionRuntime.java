package ai.mindconnect.agent.session.port.in;

import java.util.List;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.session.domain.AnswerDelivery;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.common.Facade;

/**
 * Sessions and their turns as one piece a program holds: open a session, run a turn in it, answer
 * what the turn asks, and close what runs the turns when done.
 *
 * <p>Each verb does one thing. {@link #run} and {@link #submit} always start a new turn, whose id
 * the runtime makes; {@link #resume} and {@link #submitResume} answer what a waiting turn asks;
 * {@link #steer} says something into a turn underway. {@link #run} and {@link #resume} wait until
 * the turn stands still and return it as it stands then; {@link #submit} and {@link #submitResume}
 * return at once, and what happens is heard by the listener of {@link #submit}. A turn keeps its
 * id through every wait for an answer: the answer continues the same turn.
 *
 * <p>A host that needs more than a program does — a user's sessions, what waits in a session, its
 * usage, whether its whole tree has come to rest ({@link TurnService#awaitIdle}, for a session
 * whose sub-agents work in the background) — asks the {@link SessionService} and the
 * {@link TurnService} of the plugin registry it handed to the builder.
 */
@Facade
public interface SessionRuntime extends AutoCloseable {

    /**
     * Opens the session {@code spec} describes — its user, agent, directory, parent, or the session
     * it starts from ({@link SessionSpec#forkOf}); it is there at once.
     */
    Session open(SessionSpec spec);

    /**
     * As {@link #open(SessionSpec)}, with {@code listener} hearing the session and every session
     * beneath it from before anything can happen in it: every turn of the tree and what changes
     * about its sessions. There is no handle to let it go by: it listens until the runtime is
     * closed. It is told on a thread of its own, so {@link #run} may return before it has heard the
     * turn's last events: a program that reads a turn's stream and then its end hears both, in
     * order, with {@link #submit}.
     */
    Session open(SessionSpec spec, SessionListener listener);

    /**
     * Hears an existing session and every session beneath it, however deep — the sessions of its
     * sub-agents and its forks taken as children — from now on, until the subscription is closed.
     * Each event says which session and turn it is from. Told on a thread of its own, as the
     * listener of {@link #open(SessionSpec, SessionListener)} is.
     */
    Subscription listen(SessionId session, SessionListener listener);

    /**
     * The session with this id as it is stored, to continue it — after a restart, where the store
     * keeps sessions durably; the in-memory default only knows what this process opened.
     *
     * @throws IllegalArgumentException if there is no such session
     */
    Session getSession(SessionId id);

    /**
     * Says {@code message} in the session and returns the answer; a further message in the same
     * session continues the conversation. A turn that ends without an answer — it stops to ask,
     * runs out of output tokens or is cancelled — is not passed off as an empty answer: it is thrown
     * as a {@link TurnNotCompletedException}, whose outcome says which and lists what the turn asks;
     * a turn that failed is thrown as a {@link TurnFailedException}, whose failure says what went
     * wrong. A program whose turns may ask, or that says more than text, uses {@link #run}.
     *
     * @throws TurnRefusedException if a guard refuses the message
     */
    default String ask(SessionId session, String message) {
        return run(TurnRequest.text(session, message)).answered().text();
    }

    /**
     * Starts a new turn with {@code request} and waits until it stands still: completed, failed,
     * cancelled, or waiting for an answer with nothing of it working any more
     * ({@link Turn#waitsForAnswer()}), which lists all it asks in its interruptions, for {@link #resume}. While another turn of the session runs or waits,
     * the new one stands in line behind it and this call waits that long. A request asked for a
     * typed answer ({@link TurnRequest#answerAs}) gives it with {@link Turn#answer(Class)}.
     *
     * @throws TurnRefusedException if a guard refuses the request; no turn exists then
     */
    Turn run(TurnRequest request);

    /**
     * Starts a new turn with {@code request} and returns at once with its id. {@code listener} hears
     * the turn to its end, through every wait for an answer — which is why {@link #submitResume}
     * takes none — and is let go then, or when the runtime is closed; {@link TurnListener#NOBODY}
     * where nobody hears it.
     *
     * @throws IllegalArgumentException if there is no such session, or it has no agent
     * @throws TurnRefusedException if a guard refuses the request; no turn exists then, and no
     *         listener stays behind
     */
    TurnId submit(TurnRequest request, TurnListener listener);

    /**
     * The turn as it stands now — its status while it runs, the interruptions it waits with, its
     * outcome once it is over.
     *
     * @throws IllegalArgumentException if there is no such turn
     */
    Turn getTurn(TurnId id);

    /**
     * Answers what the turn asks — its own questions, those of a sub-agent it waits for, or, for a
     * sub-agent's turn in the background, that turn's own, whose id its {@code Interruption} names —
     * and waits until the turn stands still again. Interruptions left unanswered stay open, and the
     * turn comes back with them. With no answers nothing is set going, and a turn that stands still
     * already is returned at once.
     *
     * @throws IllegalArgumentException if there is no such turn, or for an answer to a call the
     *         turn never had
     */
    Turn resume(TurnId id, InterruptionAnswer... answers);

    /**
     * As {@link #resume}, without waiting: how the turn goes on is heard by the listener of {@link #submit}.
     *
     * @return what arrived: the turns that took the answers and those of {@code answers} that were
     *         not delivered — answered first by someone else or the approval time limit, or of another
     *         kind than the question ({@link TurnService#submitResume(TurnId, List)})
     * @throws IllegalArgumentException as {@link #resume}
     */
    AnswerDelivery submitResume(TurnId id, InterruptionAnswer... answers);

    /**
     * Says {@code content} into a turn that has not ended — text, and images or documents beside
     * it. The turn reads it after the tool calls underway, before the model is asked again; a turn
     * that waits for an answer reads it once answered. A message the turn accepted is never lost:
     * if the turn ends before reading it, it becomes the session's next turn.
     *
     * @return {@link Steering#TURN_NOT_RUNNING} when the turn has ended and nothing happened; then
     *         {@link #run} is the way
     * @throws IllegalArgumentException if there is no such turn
     */
    Steering steer(TurnId id, List<ContentPart> content);

    /**
     * Tells the turn to stop, without waiting; it ends cancelled at the next point it can — what a
     * {@link #run} that waits for it then returns.
     */
    void cancel(TurnId id);

    /**
     * The messages stored in the session, oldest first: what every turn of it wrote — the user's
     * messages, the tool calls and results, the answers — as the session keeps them. A hook on the
     * model call changes what the model reads, not this.
     */
    List<TurnMessage> getMessages(SessionId session);

    /** Stops what runs the turns and lets go of what the runtime holds; turns that are running are not waited for. */
    @Override
    void close();
}
