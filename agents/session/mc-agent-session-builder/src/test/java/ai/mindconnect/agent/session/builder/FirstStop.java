package ai.mindconnect.agent.session.builder;

import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;

/**
 * Listens to a turn until it is told to stand still and closes the listener's place there, as a
 * host does that streams a turn to its first stop.
 */
final class FirstStop implements TurnListener {

    private final TurnListener listener;
    private final CompletableFuture<Turn> stop = new CompletableFuture<>();
    /** Closed from the listener's thread, which may be told the stop before {@code follow} has returned. */
    private final CompletableFuture<Subscription> place = new CompletableFuture<>();

    private FirstStop(TurnListener listener) {
        this.listener = listener;
    }

    /** @return completes with the stop as {@code listener} was told it, after everything it heard before */
    static CompletableFuture<Turn> of(TurnService turnService, TurnId turnId, TurnListener listener) {
        FirstStop firstStop = new FirstStop(listener);
        firstStop.place.complete(turnService.follow(turnId, firstStop));
        return firstStop.stop;
    }

    @Override
    public void event(TurnEvent event) {
        listener.event(event);
    }

    @Override
    public void waiting(Turn turn) {
        ended(turn);
    }

    @Override
    public void ended(Turn turn) {
        place.thenAccept(Subscription::close);
        stop.complete(turn);
    }
}
