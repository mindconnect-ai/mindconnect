package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.domain.WaitingMessage;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * Tells a turn's stops once the queue has recorded them: its end — {@code done},
 * {@code error} for a turn that failed, {@code cancelled} for one that was cancelled —
 * and that it waits for an answer, once it stands still: nothing of it works any more and a call
 * of it asks. Told after the fact, so whoever hears a stop and asks for
 * the turn finds it stopped; and told for every way a turn task stops, so no stop goes unsaid.
 * Each stop carries the turn as the transition left it, and every turn it runs under
 * ({@link TurnEvent#stopOf}): what a follower needs is read here, at the transition, not
 * afterwards from a record the queue may have moved on or forgotten. A turn's end is also where
 * the steering messages it never read are handed on ({@link SteeringHandOver}).
 *
 * <p>The queue calls this on the thread of the transition, in no scope of its own: each event
 * is told in the scope the turn was submitted in, as its worker runs.
 */
final class TurnStopReporter implements TaskListener {

    private final SessionStore sessionStore;
    private final StoppedTurnReader stoppedTurnReader;
    private final SessionEventHub sessionEventHub;
    private final TurnTaskMapper turnTaskMapper;
    private final ScopeSupplier scope;
    private final TaskQueue queue;
    private final SteeringHandOver steeringHandOver;

    TurnStopReporter(SessionStore sessionStore, SessionEventHub sessionEventHub, TurnTaskMapper turnTaskMapper, ScopeSupplier scope,
                     TaskQueue queue, SteeringHandOver steeringHandOver) {
        this.sessionStore = sessionStore;
        this.stoppedTurnReader = new StoppedTurnReader(sessionStore);
        this.sessionEventHub = sessionEventHub;
        this.turnTaskMapper = turnTaskMapper;
        this.scope = scope;
        this.queue = queue;
        this.steeringHandOver = steeringHandOver;
    }

    /**
     * COMPLETED, FAILED or CANCELLED: the turn's end, made from the turn as the queue left it. This
     * is the one place every end of a turn passes, so here the turn takes no steering message any
     * more, and what it accepted and never read is said as a new turn once its end is told.
     */
    @Override
    public void onTerminal(TaskRecord task) {
        if (ToolCallWorker.TYPE.equals(task.type())) {
            turnOf(task).ifPresent(this::tellWaiting);
        }
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            Turn turn = turnTaskMapper.turn(task);
            scope.runIn(CallerBoundWorker.scopeOf(task), () -> {
                List<WaitingMessage> left = steeringHandOver.close(turn);
                tell(task, turn, endOf(turn));
                steeringHandOver.handOn(turn, left);
            });
        }
    }

    /**
     * A task parked. A call's task parks with its question, and a turn's own task parks on its
     * calls: either may be the last of the turn to stop working, which is when the turn stands
     * still.
     */
    @Override
    public void onSuspended(TaskRecord task) {
        if (ToolCallWorker.TYPE.equals(task.type())) {
            turnOf(task).ifPresent(this::tellWaiting);
        } else if (TurnTaskMapper.TYPE.equals(task.type())) {
            tellWaiting(task);
        }
    }

    /** The task of the turn that made the call, as it stands now. */
    private Optional<TaskRecord> turnOf(TaskRecord callTask) {
        return Optional.ofNullable(callTask.parentTaskId()).flatMap(queue::get)
                .filter(turnTask -> TurnTaskMapper.TYPE.equals(turnTask.type()));
    }

    /**
     * Tells that the turn waits, where it stands still for an answer — to a question of a call of
     * its own or to one of a sub-agent it waits for: nothing of it works any more. Looked at each
     * time something of the turn stops working — a call parks or ends, its own task parks — and
     * told when that was the last of it. A turn of which something still works stands not still,
     * whatever it asks already; one that waits for nothing but its tools asks nothing, and
     * neither does one that is being stopped.
     */
    private void tellWaiting(TaskRecord turnTask) {
        // Parked before it began, it stands in its session's line and has made no call yet.
        if (turnTask.cancelRequested() || !turnTask.state().containsKey(TurnTaskMapper.BEGUN)) {
            return;
        }
        // In the scope the turn was submitted in: what it asks is read from its session.
        scope.runIn(CallerBoundWorker.scopeOf(turnTask), () -> {
            Turn turn = turnTaskMapper.turn(turnTask);
            if (turn.waitsForAnswer()) {
                tell(turnTask, turn, TurnEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(),
                        new SessionStreamEvent.Waiting()));
            }
        });
    }

    /**
     * The end of a turn as its event, made from the turn as it stands: {@code cancelled} for one that
     * was cancelled — whether the queue stopped its task or the loop saw the stop and ended the turn
     * itself, which leaves an outcome and is no other end for that —, {@code done} for any other turn
     * that came to an outcome, {@code error} for one that failed.
     */
    private static TurnEvent endOf(Turn turn) {
        if (turn.status() == TurnStatus.CANCELLED) {
            return TurnEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(), new SessionStreamEvent.Cancelled(
                    turn.failure().map(TurnFailure::message).orElse("The turn was cancelled")));
        }
        if (turn.outcome().isEmpty()) {
            return TurnEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(), new SessionStreamEvent.Failed(
                    turn.failure().orElse(new TurnFailure(TurnFailure.Kind.OTHER, "The turn failed"))));
        }
        TurnOutcome outcome = turn.outcome().get();
        return TurnEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(), new SessionStreamEvent.Done(
                turn.status(), outcome.text(), outcome.incompleteReason(), outcome.roundCap()));
    }

    private void tell(TaskRecord task, Turn turn, TurnEvent event) {
        scope.runIn(CallerBoundWorker.scopeOf(task), () -> {
            List<TurnId> turns = turnTaskMapper.withTurnsAbove(task);
            // Every turn above stands as this stop leaves it: one that waits for this turn waits for its question too.
            List<Turn> stopped = new ArrayList<>(List.of(stoppedTurnReader.asStopped(turn)));
            turns.stream().skip(1).map(turnTaskMapper::turn).flatMap(Optional::stream)
                    .map(stoppedTurnReader::asStopped).forEach(stopped::add);
            sessionStore.findById(event.sessionId()).ifPresent(session ->
                    sessionEventHub.publish(session, turns, event.withStoppedTurns(stopped)));
        });
    }
}
