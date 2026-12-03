package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.Turn;

/**
 * Hears one turn from where it is followed to its end, through every wait for an answer
 * ({@link SessionRuntime#runAsync}). Called in the order things happen; every event up to a stop is
 * handed to {@link #event} before {@link #waiting} or {@link #ended} is told that stop. An
 * implementation that throws loses that call and costs the turn nothing.
 */
public interface TurnListener {

    /**
     * Something happened in the turn's session or in a session beneath it — a sub-agent's, which
     * {@link SessionEvent#ofSubAgent()} marks.
     */
    void event(SessionEvent event);

    /**
     * The turn stands still with a question, each time it does: {@code turn} lists what it asks in
     * its interruptions, as the stop told it.
     */
    default void waiting(Turn turn) {
    }

    /**
     * The turn is over — completed, failed or cancelled — told exactly once, also for a turn that
     * was over before anyone listened.
     */
    default void ended(Turn turn) {
    }
}
