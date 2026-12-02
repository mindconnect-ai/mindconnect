package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.service.SessionEventHub;

/**
 * A {@link TurnFollow} on the hub of this process: the stops the turn tells there complete it, and
 * a look every {@link StopWaiters#RECHECK} completes it with a stop no event here tells — one made
 * in another process. The look takes a stop it finds only once it has found it twice in a row: a
 * stop made here is told by its event within moments, which keeps the listener complete.
 */
final class FollowedTurn implements TurnFollow, SessionEventListener {

    private final TurnId turnId;
    private final SessionEventListener listener;
    private final TurnService turnService;
    private final CompletableFuture<Turn> standstill = new CompletableFuture<>();
    private final CompletableFuture<Turn> end = new CompletableFuture<>();
    private volatile Turn turn;
    private volatile Subscription subscription;
    private volatile CompletableFuture<Void> looking;
    /** The stop told last, by an event, by the turn as it stood when followed, or by a look. */
    private volatile Turn told;
    /** A stop the last look found and nobody told yet. */
    private volatile Turn found;

    FollowedTurn(Turn turn, SessionEventListener listener, TurnService turnService) {
        this.turnId = turn.id();
        this.turn = turn;
        this.listener = listener;
        this.turnService = turnService;
    }

    /** Subscribes on the hub, takes the turn as it stands once that is in place, and starts looking. */
    FollowedTurn begin(SessionEventHub hub, StopWaiters stopWaiters) {
        looking = stopWaiters.everyRecheck(this::look);
        Subscription subscribed = hub.follow(turn.sessionId(), turnId, this);
        subscription = subscribed;
        if (end.isDone()) {
            subscribed.close();     // it ended while the subscription was being set up
        }
        turn = turnService.find(turnId).orElse(turn);
        if (turn.standsStill()) {
            tell(turn);
        }
        // A holder that drops a future it waits on lets go of the turn.
        standstill.whenComplete((stood, failure) -> releaseIfCancelled(standstill));
        end.whenComplete((ended, failure) -> releaseIfCancelled(end));
        return this;
    }

    @Override
    public Turn turn() {
        return turn;
    }

    @Override
    public CompletableFuture<Turn> standstill() {
        return standstill;
    }

    @Override
    public CompletableFuture<Turn> end() {
        return end;
    }

    @Override
    public void onEvent(SessionEvent event) {
        if (end.isDone()) {
            return;
        }
        try {
            listener.onEvent(event);
        } catch (RuntimeException e) {
            // As for any listener: one that throws loses its event, the turn goes on.
        }
        // Its own stop, or a sub-agent's it waits for as the turn above it; a sub-agent in the
        // background that asks carries no standstill of this turn.
        event.stopOf(turnId).filter(Turn::standsStill).ifPresent(this::tell);
    }

    /** In the scope the follow was set up in, off the hub's thread. */
    private void look() {
        Turn now = turnService.find(turnId).filter(Turn::standsStill).filter(still -> !sameStop(still, told))
                .orElse(null);
        if (now != null && sameStop(now, found)) {
            tell(now);
        } else {
            found = now;
        }
    }

    private void tell(Turn stop) {
        told = stop;
        standstill.complete(stop);
        if (stop.status().isFinal()) {
            end.complete(stop);
            release();
        }
    }

    private static boolean sameStop(Turn one, Turn other) {
        return other != null && one.status() == other.status()
                && Objects.equals(one.interruptions(), other.interruptions());
    }

    private void releaseIfCancelled(CompletableFuture<Turn> future) {
        if (future.isCancelled()) {
            close();
        }
    }

    private void release() {
        Subscription subscribed = subscription;
        if (subscribed != null) {
            subscribed.close();
        }
        looking.cancel(false);
    }

    @Override
    public void close() {
        IllegalStateException letGo = new IllegalStateException("The follow of turn " + turnId.value() + " was closed");
        standstill.completeExceptionally(letGo);
        end.completeExceptionally(letGo);
        release();
    }
}
