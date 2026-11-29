package ai.mindconnect.agent.session.api.port.out;

import ai.mindconnect.agent.session.api.domain.SessionEvent;

/**
 * Lets a plugin say something to whoever follows a session. The turn service
 * tells of turns, messages and tool calls itself; this is for what only a
 * plugin knows, as an event of a kind of its own.
 */
public interface SessionEventPublisher {

    /** Reaches the listeners of the event's session. An event for a session that does not exist goes nowhere. */
    void publish(SessionEvent event);
}
