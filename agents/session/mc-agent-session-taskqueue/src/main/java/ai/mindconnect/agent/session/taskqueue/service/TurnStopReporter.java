package ai.mindconnect.agent.session.taskqueue.service;

import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * Tells a turn's stops once the queue has recorded them: its end — {@code done}, or
 * {@code error} for a turn that broke off, was cancelled or failed before it could say a word —
 * and that it waits for an answer. Told after the fact, so whoever hears a stop and asks for
 * the turn finds it stopped; and told for every way a turn task stops, so no stop goes unsaid.
 *
 * <p>The queue calls this on the thread of the transition, in no scope of its own: each event
 * is told in the scope the turn was submitted in, as its worker runs.
 */
final class TurnStopReporter implements TaskListener {

    private final SessionStore sessions;
    private final SessionEventHub events;
    private final TurnTaskMapper turns;
    private final ScopeSupplier scope;

    TurnStopReporter(SessionStore sessions, SessionEventHub events, TurnTaskMapper turns, ScopeSupplier scope) {
        this.sessions = sessions;
        this.events = events;
        this.turns = turns;
        this.scope = scope;
    }

    /** COMPLETED, FAILED or CANCELLED: the turn's end, made from the turn as the queue left it. */
    @Override
    public void onTerminal(TaskRecord task) {
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            tell(task, SessionEventHub.endOf(turns.turn(task)));
        }
    }

    /**
     * Parked: that the turn waits, where it parked on questions of its own. A turn that stands
     * in its session's line or waits for its tools parks too, and asks nothing.
     */
    @Override
    public void onSuspended(TaskRecord task) {
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            Turn turn = turns.turn(task);
            if (asksSomething(task, turn)) {
                tell(task, SessionEvent.of(turn.sessionId(), turn.id(), turn.parent(), new SessionStreamEvent.Waiting()));
            }
        }
    }

    private static boolean asksSomething(TaskRecord task, Turn turn) {
        return !CallDecisionLog.fromState(task.state().get(TurnTaskMapper.DECISIONS))
                .interruptions(turn.id(), turn.sessionId()).isEmpty();
    }

    private void tell(TaskRecord task, SessionEvent event) {
        scope.runIn(CallerBoundWorker.scopeOf(task), () -> sessions.find(event.sessionId())
                .ifPresent(session -> events.publish(session, turns.withTurnsAbove(task), event)));
    }
}
