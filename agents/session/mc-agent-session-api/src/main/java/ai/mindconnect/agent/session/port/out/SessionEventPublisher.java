package ai.mindconnect.agent.session.port.out;

import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;

/**
 * Lets a plugin say something to whoever listens to a session. The turn service tells of turns,
 * messages and tool calls itself, and of a session being opened and of its status; this is for
 * what only a plugin knows — an event of a kind of its own, or that a session was renamed or
 * deleted.
 */
public interface SessionEventPublisher {

    /** Reaches the listeners of the event's session. An event for a session that does not exist goes nowhere. */
    void publish(TurnEvent event);

    /**
     * Reaches every contributed listener, and the listeners of the session's tree as far as the
     * session is still there: whoever deletes a session says so before it is gone.
     */
    void publish(SessionLifecycleEvent event);
}
