package ai.mindconnect.agent.session.taskqueue.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * Hands an answer to the call that asked: the answer is written onto the question, a message of
 * the asking turn's session, and the call's task is woken to read it. Whether a question is open
 * is read from that message, and the answer is set in the store's one step of changing a message
 * only where there is none yet: the first answer counts — somebody's or the approval time
 * limit's — and one that comes after it is not delivered.
 */
final class InterruptionAnswerDispatcher {

    private final SessionStore sessionStore;
    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final StoredToolCallListener storedToolCallListener;

    InterruptionAnswerDispatcher(SessionStore sessionStore, TaskQueue queue, TurnTaskMapper turnTaskMapper,
                                 StoredToolCallListener storedToolCallListener) {
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.turnTaskMapper = turnTaskMapper;
        this.storedToolCallListener = storedToolCallListener;
    }

    /** Whether the call the answer names still waits under the turn — one of its own, or of a sub-agent turn under it. */
    boolean waits(TurnId under, InterruptionAnswer answer) {
        return !waiting(under, answer).isEmpty();
    }

    /**
     * Hands the answer to the call it names under the turn. A call counts as waiting while its task
     * has not ended: its question is stored before the task parks, and a task that still runs keeps
     * the wake.
     *
     * @param timedOut whether the answer is the approval time limit's rejection
     * @return whether the answer was delivered; {@code false} when no such call waits, it asked
     *         nothing, what it asked has its answer, or the answer is none to what it asks — a reply
     *         in words to an approval, an approval to a question
     */
    boolean deliver(TurnId under, InterruptionAnswer answer, boolean timedOut) {
        return waiting(under, answer).stream().anyMatch(call -> deliver(call, answer, timedOut));
    }

    private List<TaskRecord> waiting(TurnId under, InterruptionAnswer answer) {
        return turnTaskMapper.calls(under.value(), answer.interruptionId()).stream()
                .filter(call -> !call.status().terminal()).toList();
    }

    /**
     * Writes the answer onto what the call asked last, tells an approval as resolved and wakes the
     * call. A question that has its answer already only has its call woken: should the wake of the
     * first answer be lost, the call still reads it.
     */
    private boolean deliver(TaskRecord call, InterruptionAnswer answer, boolean timedOut) {
        SessionId sessionId = SessionId.of((String) call.payload().get(ToolCallWorker.SESSION_ID));
        TurnId turnId = TurnId.of((String) call.payload().get(ToolCallWorker.TURN_ID));
        Optional<Session> session = sessionStore.find(sessionId);
        Optional<Turn> turn = turnTaskMapper.turn(turnId).filter(asking -> !asking.status().isFinal());
        Optional<TurnMessage> question = TurnHistory.lastInterruption(
                sessionStore.messages(sessionId, turnId), answer.interruptionId());
        if (session.isEmpty() || turn.isEmpty() || question.isEmpty()) {
            return false;
        }
        AtomicBoolean first = new AtomicBoolean();
        if (question.get().givenAnswer().isEmpty()) {
            boolean approval = question.get().interruptionKind().filter(Interruption.TOOL_APPROVAL::equals).isPresent();
            if (approval != answer.decidesApproval()) {
                return false;
            }
            sessionStore.updateMessageMetadata(sessionId, question.get().id(), metadata -> {
                Optional<Map<String, Object>> answered = TurnMessage.answered(metadata, answer, Instant.now(), timedOut);
                first.set(answered.isPresent());
                return answered.orElse(metadata);
            });
            if (first.get() && approval) {
                storedToolCallListener.eventsOf(session.get(), turn.get()).resolved(answer.interruptionId(),
                        timedOut ? Resolution.TIMED_OUT : answer.approved() ? Resolution.APPROVED : Resolution.REJECTED);
                if (!timedOut) {
                    ApprovalTimeLimit.withdraw(queue, turnId, answer.interruptionId());
                }
            }
        }
        // The message is the answer; the wake carries nothing.
        queue.notify(call.id(), TaskNotification.from("caller"));
        return first.get();
    }

    /** Tells that the turn goes on: what was answered runs now, and no worker of the turn is awake to say so. */
    void resumed(Turn turn) {
        sessionStore.find(turn.sessionId()).ifPresent(session ->
                storedToolCallListener.eventsOf(session, turn).resumed());
    }

    /**
     * The answers, and an approval for each open call an approval for the session covers: the other
     * calls of the same tool that wait in the same turn and are not answered here.
     */
    static List<InterruptionAnswer> withSessionApprovals(List<InterruptionAnswer> answers, List<Interruption> open) {
        List<InterruptionAnswer> all = new ArrayList<>(answers);
        Set<String> named = new HashSet<>();
        answers.forEach(answer -> named.add(answer.interruptionId()));
        for (InterruptionAnswer answer : answers) {
            if (!answer.remember()) continue;
            open.stream().filter(asked -> asked.id().equals(answer.interruptionId()) && asked.approvableForSession())
                    .findFirst()
                    .ifPresent(asked -> open.stream()
                            .filter(other -> other.toolApproval().isPresent() && other.approvableForSession()
                                    && other.turnId().equals(asked.turnId())
                                    && other.call().tool().equals(asked.call().tool())
                                    && named.add(other.id()))
                            .forEach(other -> all.add(InterruptionAnswer.approve(other.id()))));
        }
        return all;
    }
}
