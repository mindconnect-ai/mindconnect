package ai.mindconnect.agent.session.service;

import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.AgentRoundAdvisor;
import ai.mindconnect.agent.session.domain.AgentContext;
import ai.mindconnect.agent.session.domain.SessionHook;

/**
 * Runs the answer hook on the round that ends a turn, before the loop
 * writes the round down — so what a guard replaces the answer with is what
 * the session keeps and the user reads.
 */
public final class AnswerHookAdvisor implements AgentRoundAdvisor {

    private final HookRunner hookRunner;
    private final AgentContext context;

    public AnswerHookAdvisor(HookRunner hookRunner, AgentContext context) {
        this.hookRunner = hookRunner;
        this.context = context;
    }

    @Override
    public RoundOutcome aroundRound(RoundContext round, Execution execution) {
        RoundOutcome outcome = execution.proceed();
        if (outcome.outcome() != RoundOutcome.Outcome.ANSWERED || outcome.added().isEmpty()) {
            return outcome;
        }
        List<TurnMessage> added = new ArrayList<>(outcome.added());
        int last = added.size() - 1;
        TurnMessage answer = added.get(last);
        added.set(last, hookRunner.run(SessionHook.ANSWER, context, asked -> answer));
        return new RoundOutcome(added, outcome.outcome(), outcome.usage(), outcome.waitingFor());
    }
}
