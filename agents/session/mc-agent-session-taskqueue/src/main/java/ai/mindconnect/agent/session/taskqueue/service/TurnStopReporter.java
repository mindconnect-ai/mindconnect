package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.Interruption;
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
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * Tells a turn's stops once the queue has recorded them: its end — {@code done},
 * {@code error} for a turn that failed, {@code cancelled} for one that was cancelled —
 * and that it waits for an answer. Told after the fact, so whoever hears a stop and asks for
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
    private final ApprovalTimeLimit approvalTimeLimit;
    private final SteeringHandOver steeringHandOver;

    TurnStopReporter(SessionStore sessionStore, SessionEventHub sessionEventHub, TurnTaskMapper turnTaskMapper, ScopeSupplier scope,
                     ApprovalTimeLimit approvalTimeLimit, SteeringHandOver steeringHandOver) {
        this.sessionStore = sessionStore;
        this.stoppedTurnReader = new StoppedTurnReader(sessionStore);
        this.sessionEventHub = sessionEventHub;
        this.turnTaskMapper = turnTaskMapper;
        this.scope = scope;
        this.approvalTimeLimit = approvalTimeLimit;
        this.steeringHandOver = steeringHandOver;
    }

    /**
     * COMPLETED, FAILED or CANCELLED: the turn's end, made from the turn as the queue left it. This
     * is the one place every end of a turn passes, so here the turn takes no steering message any
     * more, and what it accepted and never read is said as a new turn once its end is told.
     */
    @Override
    public void onTerminal(TaskRecord task) {
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            Turn turn = turnTaskMapper.turn(task);
            // What the turn still asked nobody will answer now: its time limits go with it.
            approvalsAsked(task, turn).forEach(approvalTimeLimit::withdraw);
            scope.runIn(CallerBoundWorker.scopeOf(task), () -> {
                List<WaitingMessage> left = steeringHandOver.close(turn);
                tell(task, turn, endOf(turn));
                steeringHandOver.handOn(turn, left);
            });
        }
    }

    /**
     * Parked: that the turn waits, where it stands still for an answer — to a question of its own
     * or to one of a sub-agent it waits for, which may have asked before this turn parked — and
     * the time limit of each approval among its own. It is told at every park with a question, so
     * also while calls beside the one that asked still run. A turn that stands in its session's line
     * or waits for nothing but its tools parks too, and asks nothing.
     */
    @Override
    public void onSuspended(TaskRecord task) {
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            Turn turn = turnTaskMapper.turn(task);
            if (turn.waitsForAnswer()) {
                tell(task, turn, TurnEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(),
                        new SessionStreamEvent.Waiting()));
            }
            approvalsAsked(task, turn).forEach(approval -> approvalTimeLimit.watch(task, approval));
        }
    }

    private static List<Interruption> approvalsAsked(TaskRecord task, Turn turn) {
        return CallDecisionLog.fromState(task.state().get(TurnTaskMapper.DECISIONS))
                .interruptions(turn.id(), turn.sessionId()).stream()
                .filter(open -> Interruption.TOOL_APPROVAL.equals(open.kind())).toList();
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
            sessionStore.find(event.sessionId()).ifPresent(session ->
                    sessionEventHub.publish(session, turns, event.withStoppedTurns(stopped)));
        });
    }
}
