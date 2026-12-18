package ai.mindconnect.agent.session.builder;

import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * A listener, given with what sets a turn going, that hears the turn until it is told to stand
 * still and closes its place there, as a host does that streams a turn to its first stop.
 */
final class FirstStop implements TurnListener {

    private final TurnListener listener;
    private final CompletableFuture<Turn> stop = new CompletableFuture<>();
    private volatile Subscription place;

    FirstStop(TurnListener listener) {
        this.listener = listener;
    }

    /** Completes with the stop as the listener was told it, after everything it heard before. */
    CompletableFuture<Turn> stop() {
        return stop;
    }

    @Override
    public void onListening(TurnId turnId, Subscription place) {
        this.place = place;
    }

    @Override
    public void onEvent(TurnEvent event) {
        listener.onEvent(event);
    }

    @Override
    public void onWaiting(Turn turn) {
        onEnded(turn);
    }

    @Override
    public void onEnded(Turn turn) {
        place.close();
        stop.complete(turn);
    }
}
