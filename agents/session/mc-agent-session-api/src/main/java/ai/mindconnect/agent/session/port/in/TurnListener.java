package ai.mindconnect.agent.session.port.in;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;

/**
 * Hears turns. A listener given with what sets a turn going
 * ({@link TurnService#submit}), or put on a turn that exists ({@link TurnService#listen}), hears that
 * turn and the turns that run under it — the sub-agents it called and waits for, which
 * {@link TurnEvent#ofSubAgent()} marks — from then to its end, through every wait for an answer,
 * and {@link #onWaiting} and {@link #onEnded} for that turn alone. Nothing of another turn of the same
 * session, and of a sub-agent's turn in the background only that it started and is done. It is in
 * place before the turn is set going, so it misses nothing, and it is let go at the turn's end. A
 * {@link SessionListener} hears every turn of its session tree.
 *
 * <p>Called in the order things happen; every event and piece up to a stop is handed over before
 * {@link #onWaiting} or {@link #onEnded} is told that stop. An implementation that throws loses that
 * call and costs the turn nothing.
 */
@FunctionalInterface
public interface TurnListener {

    /** Nobody listens: the turn is set going and no place is taken for it. */
    TurnListener NOBODY = event -> { };

    /**
     * Told before anything else, on the caller's thread: the turn this listener hears and its place,
     * which lets go of the listener before the turn's end when closed — at a first standstill, or when
     * whoever it tells has left. No other method is called before this one has returned, and a turn
     * submitted with the listener is not set going before, so what is made here of the turn's id is
     * there for everything the listener hears. Never called for the listener of a session, which is
     * handed its place where it begins to listen.
     */
    default void onListening(TurnId turnId, Subscription place) {
    }

    /**
     * A whole step: the model is asked, a tool is called, has its result, an approval is asked for,
     * a sub-agent started or is done, a message is complete, the turn is done, failed or cancelled.
     * {@link TurnEvent#event()} gives its typed form, {@link TurnEvent#as} one kind, a plugin's included.
     */
    void onEvent(TurnEvent event);

    /**
     * A piece of a message while the model writes it. Whoever does not show a message as it grows
     * leaves this alone: the whole message comes as an event.
     */
    default void onDelta(TurnDelta delta) {
    }

    /**
     * A turn stands still for an answer ({@link Turn#standsStill()}): {@code turn} lists all it
     * asks in its interruptions, as it stood then. Told each time the turn comes to stand still
     * with something else to ask — so once for a turn several calls of which ask at once, and
     * again when it stands still anew after an answer let it work on.
     */
    default void onWaiting(Turn turn) {
    }

    /** A turn is over — completed, failed or cancelled — told exactly once for each turn. */
    default void onEnded(Turn turn) {
    }
}
