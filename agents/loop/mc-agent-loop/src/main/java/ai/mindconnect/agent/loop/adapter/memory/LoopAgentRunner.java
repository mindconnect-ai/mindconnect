package ai.mindconnect.agent.loop.adapter.memory;

import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.AgentRunner;

/**
 * Runs each agent as a loop of its own, with a conversation of its own kept
 * in memory: the agent starts from the task alone, and its messages do not
 * land in the caller's history. The loop an agent runs in is made from its
 * definition by whoever put the caller's loop together — the same model,
 * tools and skills, cut to what the agent names: {@code AgentLoopBuilder} of
 * {@code mc-agent-loop-builder}.
 */
public final class LoopAgentRunner implements AgentRunner {

    private final AgentResolver agentResolver;
    private final Function<AgentDefinition, AgentLoop> loopFactory;

    /** @param agentResolver the agents the caller may hand a task to */
    public LoopAgentRunner(AgentResolver agentResolver, Function<AgentDefinition, AgentLoop> loopFactory) {
        this.agentResolver = agentResolver;
        this.loopFactory = loopFactory;
    }

    @Override
    public String run(AgentTask agentTask) {
        if (agentTask.sessionName() != null || agentTask.continuesSession()) {
            throw new IllegalArgumentException("a loop keeps no sub-agent sessions to continue");
        }
        AgentDefinition agent = agentResolver.resolve(agentTask.agentName()).orElseThrow(
                () -> new IllegalArgumentException("there is no agent named " + agentTask.agentName()));
        TurnOutcome outcome = loopFactory.apply(agent)
                .start(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user(agentTask.task()));
        if (outcome.status() != TurnOutcome.Status.COMPLETED) {
            throw new IllegalArgumentException("the agent did not finish its task (" + outcome + ")");
        }
        return outcome.text();
    }
}
