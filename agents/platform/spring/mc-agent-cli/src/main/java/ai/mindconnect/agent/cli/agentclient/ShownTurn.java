package ai.mindconnect.agent.cli.agentclient;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.view.TurnEventView;
import ai.mindconnect.agent.session.view.TurnViewListener;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * Shows a turn up to the standstill its state says, as decision 0010 has it: the turn is asked
 * where it stands, and the listener's own stop of that standstill only says that every view
 * before it has been handed on. A stop the listener hears of an earlier standstill — on its way
 * when an answer came — matches nothing and decides nothing.
 */
final class ShownTurn extends TurnViewListener {

    /** How long the views may lag behind the state before the turn is shown as it stands. */
    private static final Duration CATCH_UP = Duration.ofSeconds(2);

    private final Consumer<TurnId> started;
    private final Consumer<TurnEventView> eventHandler;
    private final List<Turn> stops = new ArrayList<>();
    private volatile boolean shown;
    private volatile Subscription place;

    ShownTurn(Consumer<TurnId> started, Consumer<TurnEventView> eventHandler) {
        this.started = started;
        this.eventHandler = eventHandler;
    }

    @Override
    public void onListening(TurnId turnId, Subscription place) {
        super.onListening(turnId, place);
        this.place = place;
        started.accept(turnId);
    }

    @Override
    protected void view(TurnEventView view) {
        if (!shown) {
            eventHandler.accept(view);
        }
    }

    @Override
    public synchronized void onWaiting(Turn stopped) {
        stops.add(stopped);
        notifyAll();
    }

    @Override
    public synchronized void onEnded(Turn stopped) {
        stops.add(stopped);
        notifyAll();
    }

    /**
     * Hands on the views up to {@code standing}, lets go of the turn and says how it stands.
     *
     * @throws CancellationException if the turn was cancelled
     * @throws RuntimeException      with the turn's error if it broke off
     */
    void showUntil(Turn standing) {
        awaitStop(standing);
        shown = true;
        letGo();
        if (standing.status() == TurnStatus.CANCELLED) {
            throw new CancellationException("The turn was cancelled");
        }
        if (standing.status() == TurnStatus.FAILED) {
            throw new RuntimeException(standing.failure().map(TurnFailure::message).orElse("The turn failed"));
        }
    }

    /** Stops listening: what the turn does from now on is not shown. */
    void letGo() {
        place.close();
    }

    private synchronized void awaitStop(Turn standing) {
        long deadline = System.nanoTime() + CATCH_UP.toNanos();
        try {
            for (long left = CATCH_UP.toNanos(); left > 0 && stops.stream().noneMatch(stop -> sameStandstill(stop, standing));
                    left = deadline - System.nanoTime()) {
                TimeUnit.NANOSECONDS.timedWait(this, left);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Whether two reads of a turn stand at the same point: both ended, or both wait for the same questions. */
    static boolean sameStandstill(Turn one, Turn other) {
        return one.id().equals(other.id()) && one.status().isFinal() == other.status().isFinal()
                && askedIds(one).equals(askedIds(other));
    }

    private static Set<String> askedIds(Turn turn) {
        return turn.interruptions().stream().map(Interruption::id).collect(Collectors.toSet());
    }
}
