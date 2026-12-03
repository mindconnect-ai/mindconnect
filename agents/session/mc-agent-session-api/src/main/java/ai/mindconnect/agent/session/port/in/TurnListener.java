package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;

/**
 * Hears turns. Whoever listens to one turn ({@link SessionRuntime#runAsync},
 * {@link TurnService#follow}) hears that turn and the turns that run under it — the sub-agents it
 * called and waits for, which {@link TurnEvent#ofSubAgent()} marks — to its end, through every
 * wait for an answer, and {@link #waiting} and {@link #ended} for that turn alone. Nothing of
 * another turn of the same session, and of a sub-agent's turn in the background only that it
 * started and is done. A {@link SessionListener} hears every turn of its session tree.
 *
 * <p>Called in the order things happen; every event and piece up to a stop is handed over before
 * {@link #waiting} or {@link #ended} is told that stop. An implementation that throws loses that
 * call and costs the turn nothing.
 */
@FunctionalInterface
public interface TurnListener {

    /**
     * A whole step: the model is asked, a tool is called, has its result, an approval is asked for,
     * a sub-agent started or is done, a message is complete, the turn is done, failed or cancelled.
     * {@link TurnEvent#event()} gives its typed form, {@link TurnEvent#as} one kind, a plugin's included.
     */
    void event(TurnEvent event);

    /**
     * A piece of a message while the model writes it. Whoever does not show a message as it grows
     * leaves this alone: the whole message comes as an event.
     */
    default void delta(TurnDelta delta) {
    }

    /**
     * A turn stands still with a question, each time it does: {@code turn} lists what it asks in
     * its interruptions, as the stop told it.
     */
    default void waiting(Turn turn) {
    }

    /**
     * A turn is over — completed, failed or cancelled — told exactly once for each turn, to the
     * listener of one turn also when the turn was over before it listened.
     */
    default void ended(Turn turn) {
    }
}
