package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.AnsweredInterruption;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.service.HookRunner;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * Lets the plugins know that a call's question has the answer that counts
 * ({@link SessionHook#INTERRUPTION_ANSWER}), once it is written onto the question. Who answered is
 * the user of the scope the answer is delivered in, nobody for the time limit's.
 */
final class InterruptionAnswerHook {

    private final HookRunner hookRunner;
    private final ScopeSupplier scope;

    InterruptionAnswerHook(HookRunner hookRunner, ScopeSupplier scope) {
        this.hookRunner = hookRunner;
        this.scope = scope;
    }

    /**
     * @param call     the task of the call that asked
     * @param answered the question as stored with its answer
     * @param timedOut whether the answer is the time limit's
     */
    void answered(Session session, Turn turn, TaskRecord call, TurnMessage answered, InterruptionAnswer answer,
                  boolean timedOut) {
        Interruption interruption = new Interruption(turn.id(), session.id(), answered.interruptionKind().orElseThrow(),
                ToolCallWorker.call(call.payload()), answered.interruptionDetails(), answered.id(), null);
        hookRunner.run(SessionHook.INTERRUPTION_ANSWER, new AnsweredInterruption(
                new AgentContext(session, turn.agent(), turn.id()), interruption, answer,
                timedOut ? Optional.empty() : scope.get().userIfAny(), timedOut,
                answered.interruptionAnsweredAt().orElseThrow()), given -> answered);
    }
}
