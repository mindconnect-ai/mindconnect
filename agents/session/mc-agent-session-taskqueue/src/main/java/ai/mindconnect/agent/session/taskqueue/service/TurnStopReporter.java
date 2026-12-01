package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;

import java.util.List;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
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

    private final SessionStore sessionStore;
    private final SessionEventHub sessionEventHub;
    private final TurnTaskMapper turnTaskMapper;
    private final ScopeSupplier scope;
    private final ApprovalTimeLimit approvalTimeLimit;

    TurnStopReporter(SessionStore sessionStore, SessionEventHub sessionEventHub, TurnTaskMapper turnTaskMapper, ScopeSupplier scope,
                     ApprovalTimeLimit approvalTimeLimit) {
        this.sessionStore = sessionStore;
        this.sessionEventHub = sessionEventHub;
        this.turnTaskMapper = turnTaskMapper;
        this.scope = scope;
        this.approvalTimeLimit = approvalTimeLimit;
    }

    /** COMPLETED, FAILED or CANCELLED: the turn's end, made from the turn as the queue left it. */
    @Override
    public void onTerminal(TaskRecord task) {
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            Turn turn = turnTaskMapper.turn(task);
            // What the turn still asked nobody will answer now: its time limits go with it.
            approvalsAsked(task, turn).forEach(approvalTimeLimit::withdraw);
            tell(task, SessionEventHub.endOf(turn));
        }
    }

    /**
     * Parked: that the turn waits, where it parked on questions of its own, and the time limit
     * of each approval among them. A turn that stands in its session's line or waits for its
     * tools parks too, and asks nothing.
     */
    @Override
    public void onSuspended(TaskRecord task) {
        if (TurnTaskMapper.TYPE.equals(task.type())) {
            Turn turn = turnTaskMapper.turn(task);
            List<Interruption> asked = CallDecisionLog.fromState(task.state().get(TurnTaskMapper.DECISIONS))
                    .interruptions(turn.id(), turn.sessionId());
            if (!asked.isEmpty()) {
                tell(task, SessionEvent.of(turn.sessionId(), Optional.of(turn.id()), turn.parentId(), new SessionStreamEvent.Waiting()));
            }
            approvalsAsked(task, turn).forEach(approval -> approvalTimeLimit.watch(task, approval));
        }
    }

    private static List<Interruption> approvalsAsked(TaskRecord task, Turn turn) {
        return CallDecisionLog.fromState(task.state().get(TurnTaskMapper.DECISIONS))
                .interruptions(turn.id(), turn.sessionId()).stream()
                .filter(open -> Interruption.TOOL_APPROVAL.equals(open.kind())).toList();
    }

    private void tell(TaskRecord task, SessionEvent event) {
        scope.runIn(CallerBoundWorker.scopeOf(task), () -> sessionStore.find(event.sessionId())
                .ifPresent(session -> sessionEventHub.publish(session, turnTaskMapper.withTurnsAbove(task), event)));
    }
}
