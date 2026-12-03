package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventHub;
import ai.mindconnect.agent.session.service.SessionEventTranslator;
import ai.mindconnect.taskqueue.TaskQueue;

/**
 * Hands the caller's answers to the parked tasks that asked: the answered calls run, are refused
 * or get the answer as their result, and the turn goes on in the background.
 */
final class InterruptionAnswerDispatcher {

    private final SessionStore sessionStore;
    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final SessionEventHub sessionEventHub;

    InterruptionAnswerDispatcher(SessionStore sessionStore, TaskQueue queue, TurnTaskMapper turnTaskMapper, SessionEventHub sessionEventHub) {
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.turnTaskMapper = turnTaskMapper;
        this.sessionEventHub = sessionEventHub;
    }

    /**
     * An answer to a call that waits no longer — answered first by someone else or by the
     * approval time limit — is passed over.
     *
     * @throws IllegalArgumentException for an answer to a call the turn never had
     */
    void dispatch(Turn turn, List<InterruptionAnswer> answers) {
        TurnId turnId = turn.id();
        // All of them looked up first: an answer that fits nothing must not
        // leave the ones before it half delivered.
        List<InterruptionAnswer> inTime = new ArrayList<>();
        List<Interruption> answered = new ArrayList<>();
        for (InterruptionAnswer given : answers) {
            Optional<Interruption> open = turn.interruptions().stream()
                    .filter(waiting -> waiting.id().equals(given.interruptionId())).findFirst();
            if (open.isPresent()) {
                inTime.add(given);
                answered.add(open.get());
            } else if (!turnTaskMapper.hasCall(turnId, given.interruptionId())) {
                throw new IllegalArgumentException(
                        "Turn " + turnId + " has no open interruption " + given.interruptionId());
            }
        }
        for (int i = 0; i < inTime.size(); i++) {
            // To the task of the turn that asked — a sub-agent's when the
            // call is one of its; the turns above it are woken as it ends.
            queue.notify(answered.get(i).turnId().value(), TurnWorker.interruptionAnswer(inTime.get(i)));
            if (Interruption.TOOL_APPROVAL.equals(answered.get(i).kind())) {
                ApprovalTimeLimit.withdraw(queue, answered.get(i).turnId(), answered.get(i).id());
            }
        }
        if (!answered.isEmpty()) {
            toldResumed(turn);
        }
    }

    /**
     * The time limit of an approval has passed: the call is rejected as by a user, saying
     * {@code note}. Sent also while the turn runs, woken by another of its calls — it finds the
     * rejection when it looks next — and passed over by the turn when the call has its answer by then.
     */
    void timeLimitPassed(Turn turn, String callId, String note) {
        boolean open = turn.interruptions().stream().anyMatch(waiting -> waiting.id().equals(callId));
        queue.notify(turn.id().value(), TurnWorker.timeLimitPassed(callId, note));
        if (open) {
            toldResumed(turn);
        }
    }

    /** Told here: what was answered runs now, and no worker of the turn is awake to say so. */
    private void toldResumed(Turn turn) {
        sessionStore.find(turn.sessionId()).ifPresent(session ->
                queue.get(turn.id().value()).ifPresent(task -> sessionEventHub.publish(session,
                        turnTaskMapper.withTurnsAbove(task), SessionEventTranslator.resumed(session, turn))));
    }

    /**
     * Answers the calls a cancelled turn was waiting for, with the reason the
     * user sees on their cards. The session's next turn would close them as
     * well, but only once it begins.
     */
    void closeOpenCalls(Turn turn) {
        List<TurnMessage> results = TurnHistory.failedResultsForOpenToolCalls(
                TurnHistory.currentTurn(sessionStore.messages(turn.sessionId())),
                "Cancelled by user before the tool finished");
        if (!results.isEmpty()) {
            sessionStore.append(turn.sessionId(), results);
        }
    }
}
