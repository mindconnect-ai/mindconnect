package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;

/**
 * The managed agents as the runtime finds them by name: how an agent that
 * names another as a sub-agent gets it. Only an active one — a draft is not
 * called by anybody, and neither is one that was put out of use.
 */
public final class ManagedAgentResolver implements AgentResolver {

    private final AgentManagement agentManagement;

    public ManagedAgentResolver(AgentManagement agentManagement) {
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
