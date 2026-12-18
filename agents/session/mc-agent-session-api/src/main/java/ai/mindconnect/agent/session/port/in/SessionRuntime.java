package ai.mindconnect.agent.session.port.in;

import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.common.Facade;

/**
 * Sessions and their turns as one piece a program holds. A runtime is a container; the API is what it
 * hands out: a {@link SessionHandle} on one session ({@link #openSession}, {@link #findSession}), which
 * asks, runs, streams and answers its turns without naming the session, and for whoever works by id —
 * a host serving many clients — the {@link SessionService}, which opens, finds and reads sessions, and
 * the {@link TurnService}, which runs, answers, steers and cancels turns. Closing the runtime closes
 * its handles and what runs the turns.
 *
 * <p>The short way through a turn: {@code openSession(spec).run(request)} returns the turn once it
 * stands still; what it asks is in its interruptions, and the handle's {@code resume(answers)}
 * answers it and waits again.
 */
@Facade
public interface SessionRuntime extends AutoCloseable {

    /** The sessions: open one, find one, read what was said in it, hear what happens in it. */
    SessionService sessionService();

    /** The turns: run one, answer what it asks, say something into it, cancel it. */
    TurnService turnService();

    /**
     * Starts a runtime that was installed and not started: its plugins prepare — the data migrated, the
     * tools bound — then the turns an earlier process left run and new ones are taken. Once; again does
     * nothing. A runtime that cannot start is closed.
     *
     * @throws IllegalStateException when something it needs is missing, or a plugin cannot prepare
     */
    void start();

    /**
     * Stops what runs the turns and lets go of what the runtime holds, every listener of a session
     * or a turn included; turns that are running are not waited for.
     */
    @Override
    void close();

    /**
     * What a plugin of the runtime provides of {@code type} — the {@code LlmCallTraceRepository} of
     * the trace plugin, say. That nothing provides it is an error.
     */
    <T> T get(Class<T> type);

    /**
     * Opens a session as {@link SessionService#createSession} does, and hands it out to be asked and listened to.
     * The handle is the runtime's: closing the runtime closes every handle still open.
     *
     * @throws IllegalStateException once the runtime is closed
     */
    SessionHandle openSession(SessionSpec sessionSpec);

    /**
     * A handle on a session that exists, as {@link SessionService#findSession} finds it — to continue
     * it after a restart, say. Held by the runtime as {@link #openSession} holds its handles. Empty for
     * an id no session was opened under.
     *
     * @throws IllegalStateException once the runtime is closed
     */
    Optional<SessionHandle> openExistingSession(SessionId sessionId);
}
