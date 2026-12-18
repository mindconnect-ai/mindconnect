package ai.mindconnect.agent.session.taskqueue.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.AnswerDelivery.NotDelivered.Reason;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionStreamEvent.ApprovalResolved.Resolution;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.SessionEventTranslator;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.taskqueue.TaskNotification;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hands an answer to the call that asked: the answer is written onto the question, a message of
 * the asking turn's session, and the call's task is woken to read it. Which question an answer
 * is for and how it is written there is the loop's, the same for a bare loop
 * ({@link TurnHistory#questionFor}, {@link InterruptionAnswer#writeOnto}): what its call asked
 * last, of the answer's kind, and only where there is no answer yet — the first one counts,
 * somebody's or the approval time limit's, and one that comes after it is not delivered. What a
 * session adds is here: finding the call's task, telling the answer, waking the call, and the
 * approval's time limit.
 */
final class InterruptionAnswerDispatcher {

    private static final Logger log = LoggerFactory.getLogger(InterruptionAnswerDispatcher.class);

    private final SessionStore sessionStore;
    private final TaskQueue queue;
    private final TurnTaskMapper turnTaskMapper;
    private final TurnStream turnStream;
    private final InterruptionAnswerHook answerHook;
    private final ScopeSupplier scope;

    InterruptionAnswerDispatcher(SessionStore sessionStore, TaskQueue queue, TurnTaskMapper turnTaskMapper,
                                 TurnStream turnStream, InterruptionAnswerHook answerHook, ScopeSupplier scope) {
        this.sessionStore = sessionStore;
        this.queue = queue;
        this.turnTaskMapper = turnTaskMapper;
        this.turnStream = turnStream;
        this.answerHook = answerHook;
        this.scope = scope;
    }

    /**
     * Wakes each call that parks though what it asked last has its answer. An answer is written
     * onto the question first and its call woken after, and a process that dies in between leaves
     * a call nobody would wake again: a question without a card, and a turn that waits for good.
     * Run when a runtime begins to run the queue's work: a start is what certainly follows a
     * process that died, whether the question has a time limit or not, and no delivery of this
     * runtime is under way then whose telling the wake would overtake. Each call is read in the
     * scope it was made in; one that cannot be read stays parked and keeps no other from being woken.
     */
    void wakeAnswered() {
        for (TaskRecord call : queue.byStatus(TaskStatus.SUSPENDED, Integer.MAX_VALUE)) {
            if (ToolCallWorker.TYPE.equals(call.type()) && call.state().containsKey(ToolCallWorker.ASKS)) {
                try {
                    scope.runIn(CallerBoundWorker.scopeOf(call), () -> wakeIfAnswered(call));
                } catch (RuntimeException e) {
                    log.warn("Whether the parked call {} has its answer cannot be read: {}", call.id(), e.toString());
                }
            }
        }
    }

    /** Wakes the call of the task where what it asked last has its answer. */
    private void wakeIfAnswered(TaskRecord call) {
        SessionId sessionId = SessionId.of((String) call.payload().get(ToolCallWorker.SESSION_ID));
        if (sessionStore.findById(sessionId).isPresent() && TurnHistory.lastInterruption(
                        sessionStore.findMessages(sessionId, TurnId.of((String) call.payload().get(ToolCallWorker.TURN_ID))),
                        (String) call.payload().get(ToolCallWorker.CALL_ID))
                .filter(question -> question.interruptionAnswer().isPresent()).isPresent()) {
            queue.notify(call.id(), TaskNotification.from("answered"));
        }
    }

    /**
     * The tasks of the call the answer names that still wait under the turn — its own call, or one
     * of a sub-agent turn under it: one walk of the turn's tasks, for whoever looks whether the
     * call waits there and then delivers ({@link #deliver}).
     */
    List<TaskRecord> waiting(TurnId under, InterruptionAnswer answer) {
        return waiting(turnTaskMapper.calls(under.value(), answer.interruptionId()));
    }

    /** Those of the call's tasks that have not ended: a call counts as waiting until its task has. */
    static List<TaskRecord> waiting(List<TaskRecord> calls) {
        return calls.stream().filter(call -> !call.status().terminal()).toList();
    }

    /**
     * Hands the answer to the call, one of {@code waiting}. A call counts as waiting while its task
     * has not ended: its question is stored before the task parks, and a task that still runs keeps
     * the wake.
     *
     * @param waiting the tasks of the call the answer names that have not ended ({@link #waiting})
     * @param under   the turn the call waits under, which goes on with the answer and says so: the
     *                asking turn itself, or the turn that waits for it
     * @param limitOf the question whose time limit gives the answer, by the id of its message;
     *                empty for an answer somebody gave
     * @return why the answer was not delivered; empty when it was. {@link Reason#WRONG_KIND} when
     *         what a waiting call asked last is open but asks for another kind of answer — a reply
     *         in words to an approval, an approval to a question — and stays open;
     *         {@link Reason#NOT_WAITING} for every other refusal: no such call waits, it asked
     *         nothing, what it asked last has its answer or is not the time limit's question
     */
    Optional<Reason> deliver(List<TaskRecord> waiting, Turn under, InterruptionAnswer answer, Optional<String> limitOf) {
        Reason refused = Reason.NOT_WAITING;
        for (TaskRecord call : waiting) {
            Optional<Reason> refusal = deliver(call, under, answer, limitOf);
            if (refusal.isEmpty()) {
                return refusal;
            }
            refused = refusal.get() == Reason.WRONG_KIND ? Reason.WRONG_KIND : refused;
        }
        return Optional.of(refused);
    }

    /**
     * Writes the answer onto what the call asked last and, where this answer is the one kept, tells
     * it, lets the plugins know ({@link InterruptionAnswerHook}) and wakes the call. The
     * telling comes first, so that whoever follows the turn hears of the answer before anything the
     * call does with it, and it cannot keep the call from being woken: what fails in it is logged
     * and lost, as with every message a call writes. The
     * approval's time limit is withdrawn last. Should the process die between the write and the
     * wake, the call is woken when a runtime starts ({@link #wakeAnswered}).
     */
    private Optional<Reason> deliver(TaskRecord call, Turn under, InterruptionAnswer answer, Optional<String> limitOf) {
        SessionId sessionId = SessionId.of((String) call.payload().get(ToolCallWorker.SESSION_ID));
        TurnId turnId = TurnId.of((String) call.payload().get(ToolCallWorker.TURN_ID));
        Optional<Session> session = sessionStore.findById(sessionId);
        Optional<Turn> turn = (turnId.equals(under.id()) ? Optional.of(under) : turnTaskMapper.turn(turnId))
                .filter(asking -> !asking.status().isFinal());
        if (session.isEmpty() || turn.isEmpty()) {
            return Optional.of(Reason.NOT_WAITING);
        }
        List<TurnMessage> asked = sessionStore.findMessages(sessionId, turnId);
        Optional<TurnMessage> question = TurnHistory.questionFor(asked, answer);
        if (question.isEmpty()) {
            // Open but of another kind than the answer, or nothing open asks for it.
            return Optional.of(TurnHistory.lastInterruption(asked, answer.interruptionId())
                    .filter(last -> last.interruptionAnswer().isEmpty()).isPresent()
                    ? Reason.WRONG_KIND : Reason.NOT_WAITING);
        }
        // The one writing of an answer, as a bare loop writes it; a time limit answers its own question only.
        Optional<TurnMessage> kept = question.filter(open -> limitOf.map(open.id()::equals).orElse(true))
                .flatMap(open -> answer.writeOnto(open, limitOf.isPresent(),
                        (messageId, change) -> sessionStore.updateMessageMetadata(sessionId, messageId, change)));
        if (kept.isEmpty()) {
            return Optional.of(Reason.NOT_WAITING);     // not the time limit's question, or somebody's answer was written first
        }
        TurnMessage answered = kept.get();
        told(answer, () -> {
            SessionEventTranslator stream = turnStream.of(session.get(), turn.get());
            stream.report(new TurnStreamEvent.MessageWritten(answered));
            if (answer.decidesApproval()) {
                stream.resolved(answer.interruptionId(), limitOf.isPresent() ? Resolution.TIMED_OUT
                        : answer.approved() ? Resolution.APPROVED : Resolution.REJECTED);
            }
            // What was answered runs now, and no worker of the turn is awake to say that it goes on.
            sessionStore.findById(under.sessionId()).ifPresent(waits -> turnStream.of(waits, under).resumed());
        });
        told(answer, () -> answerHook.answered(session.get(), turn.get(), call, answered, answer, limitOf.isPresent()));
        // The message is the answer; the wake carries nothing.
        queue.notify(call.id(), TaskNotification.from("answered"));
        if (limitOf.isEmpty()) {
            told(answer, () -> ApprovalTimeLimit.withdraw(queue, answered.id()));
        }
        return Optional.empty();
    }

    /** Runs what follows a kept answer and cannot undo it: a failure there is logged and costs nothing else. */
    private static void told(InterruptionAnswer answer, Runnable telling) {
        try {
            telling.run();
        } catch (RuntimeException e) {
            log.warn("Telling of the answer to {} failed: {}", answer.interruptionId(), e.toString());
        }
    }

    /**
     * An approval for each open call an approval for the session among the answers covers: the
     * other calls of the same tool that wait in the same turn and are not answered here.
     */
    static List<InterruptionAnswer> sessionApprovals(List<InterruptionAnswer> answers, List<Interruption> open) {
        List<InterruptionAnswer> covered = new ArrayList<>();
        Set<String> named = new HashSet<>();
        answers.forEach(answer -> named.add(answer.interruptionId()));
        for (InterruptionAnswer answer : answers) {
            if (answer.remember().isEmpty()) continue;
            open.stream().filter(asked -> asked.id().equals(answer.interruptionId()) && asked.approvableForSession())
                    .findFirst()
                    .ifPresent(asked -> open.stream()
                            .filter(other -> other.toolApproval().isPresent() && other.approvableForSession()
                                    && other.turnId().equals(asked.turnId())
                                    && other.call().tool().equals(asked.call().tool())
                                    && named.add(other.id()))
                            .forEach(other -> covered.add(InterruptionAnswer.approve(other.id()))));
        }
        return covered;
    }
}
