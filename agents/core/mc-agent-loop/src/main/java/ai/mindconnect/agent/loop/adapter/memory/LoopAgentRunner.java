package ai.mindconnect.agent.loop.adapter.memory;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.service.DefaultAgentLoop;

/**
 * Runs each agent as a loop of its own, with a conversation of its own: the
 * agent starts from the task alone, its messages do not land in the caller's
 * history, and it runs on its definition's instructions and on the tools of
 * the program that its definition names. The program says once which agents
 * and which tools there are; each agent takes its share.
 */
public final class LoopAgentRunner implements AgentRunner {

    private final AgentResolver agentResolver;
    private final LlmProvider model;
    private final ToolResolver toolResolver;

    /** @param toolResolver every tool of the program, of which each agent gets the ones it names */
    public LoopAgentRunner(AgentResolver agentResolver, LlmProvider model, ToolResolver toolResolver) {
        this.agentResolver = agentResolver;
        this.model = model;
        this.toolResolver = toolResolver;
    }

    @Override
    public String run(AgentTask agentTask) {
        AgentDefinition agent = agentResolver.resolve(agentTask.agentName()).orElseThrow(
                () -> new IllegalArgumentException("there is no agent named " + agentTask.agentName()));
        TurnOutcome outcome = DefaultAgentLoop.of(model, agent.instructions(), toolResolver.narrowedTo(agent))
                .start(TurnContext.of(new InMemoryTurnJournal(), event -> { }), TurnMessage.user(agentTask.task()));
        if (outcome.status() != TurnOutcome.Status.COMPLETED) {
            throw new IllegalArgumentException("the agent did not finish its task (" + outcome + ")");
        }
        return outcome.text();
    }
}
