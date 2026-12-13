package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;

/**
 * The managed agents as the runtime finds them by name: how an agent that names another as a sub-agent gets
 * it. Only an active one — a draft is not called by anybody, and neither is one that was put out of use.
 * Which of them the session's user may call is the access plugin's to say, which decorates the
 * {@link ai.mindconnect.agent.management.port.in.ManagedAgentResolver} this is made by.
 */
public final class ActiveAgentResolver implements AgentResolver {

    private final AgentManagement agentManagement;

    /** @param agentManagement the agents themselves */
    public ActiveAgentResolver(AgentManagement agentManagement) {
        this.agentManagement = agentManagement;
    }

    @Override
    public List<AgentDefinition> all() {
        return agentManagement.getAgents().stream()
                .filter(agent -> agent.status() == ManagedAgent.Status.ACTIVE)
                .map(ManagedAgent::definition)
                .toList();
    }

    @Override
    public Optional<AgentDefinition> resolve(String agentName) {
        return agentManagement.findAgentByName(agentName)
                .filter(agent -> agent.status() == ManagedAgent.Status.ACTIVE)
                .map(ManagedAgent::definition);
    }
}
