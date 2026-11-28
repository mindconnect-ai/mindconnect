package ai.mindconnect.agent.capabilities.service;

import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnOutcome;
import ai.mindconnect.agent.loop.port.in.AgentLoop;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.port.out.TurnJournal;

/**
 * Runs each agent as a loop of its own, with a conversation of its own: the
 * agent starts from the task alone, and its messages do not land in the
 * caller's history. Which model and which tools an agent runs on is the
 * program's to say, from what the agent's definition names — so the loop is
 * made by a function the program hands over.
 */
public final class LoopAgentRunner implements AgentRunner {

    private final AgentResolver agentResolver;
    private final Function<AgentDefinition, AgentLoop> loopFactory;
    private final Supplier<TurnJournal> journalFactory;

    /**
     * @param loopFactory    the loop an agent runs in, made from its definition
     * @param journalFactory a new, empty conversation for every task
     */
    public LoopAgentRunner(AgentResolver agentResolver, Function<AgentDefinition, AgentLoop> loopFactory,
                           Supplier<TurnJournal> journalFactory) {
        this.agentResolver = agentResolver;
        this.loopFactory = loopFactory;
        this.journalFactory = journalFactory;
    }

    @Override
    public String run(AgentTask agentTask) {
        AgentDefinition agent = agentResolver.resolve(agentTask.agentName()).orElseThrow(
                () -> new IllegalArgumentException("there is no agent named " + agentTask.agentName()));
        TurnOutcome outcome = loopFactory.apply(agent)
                .start(TurnContext.of(journalFactory.get(), event -> { }), TurnMessage.user(agentTask.task()));
        if (outcome.status() != TurnOutcome.Status.COMPLETED) {
            throw new IllegalArgumentException("the agent did not finish its task (" + outcome + ")");
        }
        return outcome.text();
    }
}
