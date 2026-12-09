package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.common.Facade;

/**
 * Sessions and their turns as one piece a program holds. A runtime is a container, a service is
 * the API: the runtime hands out the {@link SessionService}, which opens, finds and reads sessions,
 * and the {@link TurnService}, which runs, answers, steers and cancels turns, and closes what runs
 * the turns when done.
 *
 * <p>The short way through a turn: {@code turnService().run(request)} returns the turn once it
 * stands still; what it asks is in its interruptions, and {@code turnService().resume(turn.id(),
 * answers)} answers it and waits again.
 */
@Facade
public interface SessionRuntime extends AutoCloseable {

    /** The sessions: open one, find one, read what was said in it, hear what happens in it. */
    SessionService sessionService();

    /** The turns: run one, answer what it asks, say something into it, cancel it. */
    TurnService turnService();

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

    /** Opens a session as {@link SessionService#open} does, and hands it out to be asked and listened to. */
    default SessionHandle openSession(SessionSpec sessionSpec) {
        Session session = sessionService().open(sessionSpec);
        return new SessionHandle(sessionService(), turnService(), session);
    }
}
