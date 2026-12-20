package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;

/**
 * A session listener that keeps what it is told: each family in a list of its own, and all of it
 * in the order it was told as short lines — {@code event done}, {@code delta TEXT},
 * {@code waiting <turn>}, {@code ended <turn>}, {@code session StatusChanged BUSY}.
 */
class SessionRecording implements SessionListener {

    final List<TurnEvent> events = new CopyOnWriteArrayList<>();
    final List<TurnDelta> deltas = new CopyOnWriteArrayList<>();
    final List<Turn> waits = new CopyOnWriteArrayList<>();
    final List<Turn> ends = new CopyOnWriteArrayList<>();
    final List<SessionLifecycleEvent> lifecycle = new CopyOnWriteArrayList<>();
    final List<String> told = new CopyOnWriteArrayList<>();
    private final Consumer<TurnEvent> onEvent;

    SessionRecording() {
        this(event -> { });
    }

    private SessionRecording(Consumer<TurnEvent> onEvent) {
        this.onEvent = onEvent;
    }

    /** A listener of which a test only wants the turn events. */
    static SessionRecording ofEvents(Consumer<TurnEvent> onEvent) {
        return new SessionRecording(onEvent);
    }

    @Override
    public void onEvent(TurnEvent event) {
        events.add(event);
        told.add("event " + event.kind());
        onEvent.accept(event);
    }

    @Override
    public void onDelta(TurnDelta delta) {
        deltas.add(delta);
        told.add("delta " + delta.kind());
    }

    @Override
    public void onWaiting(Turn turn) {
        waits.add(turn);
        told.add("waiting " + turn.id().value());
    }

    @Override
    public void onEnded(Turn turn) {
        ends.add(turn);
        told.add("ended " + turn.id().value());
    }

    @Override
    public void onEvent(SessionLifecycleEvent event) {
        lifecycle.add(event);
        told.add("session " + event.getClass().getSimpleName()
                + (event instanceof SessionLifecycleEvent.StatusChanged changed ? " " + changed.status() : ""));
    }
}
