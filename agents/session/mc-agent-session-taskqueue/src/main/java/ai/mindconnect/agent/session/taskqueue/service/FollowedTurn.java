package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.service.SessionEventHub;

/**
 * A {@link TurnFollow} on the hub of this process, standing between the hub and the caller's
 * listener: what the hub says of the turn is passed on, and each stop — the hub's, the one the
 * turn stood at when the follow was set up, or one no event here tells, made in another process
 * and found by a look every {@link StopWaiters#RECHECK} — is told to the listener once and then
 * completes the futures. The look takes a stop it finds only once it has found it twice in a row:
 * a stop made here is told by its event within moments, which keeps the listener complete.
 */
final class FollowedTurn implements TurnFollow, TurnListener {

    private final TurnId turnId;
    private final TurnListener listener;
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

    FollowedTurn(Turn turn, TurnListener listener, TurnService turnService) {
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
    public void event(TurnEvent event) {
        if (!end.isDone()) {
            listener.event(event);
        }
    }

    @Override
    public void delta(TurnDelta delta) {
        if (!end.isDone()) {
            listener.delta(delta);
        }
    }

    @Override
    public void waiting(Turn stop) {
        tell(stop);
    }

    @Override
    public void ended(Turn stop) {
        tell(stop);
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

    /** One stop at a time, and each once: the hub, the look and the set-up may all find the same one. */
    private synchronized void tell(Turn stop) {
        if (end.isDone() || sameStop(stop, told)) {
            return;
        }
        told = stop;
        try {
            if (stop.status().isFinal()) {
                listener.ended(stop);
            } else {
                listener.waiting(stop);
            }
        } catch (RuntimeException e) {
            // As for any listener: one that throws loses that call, the follow goes on.
        }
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
