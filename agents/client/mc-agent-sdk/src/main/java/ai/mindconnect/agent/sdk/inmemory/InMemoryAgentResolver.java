package ai.mindconnect.agent.sdk.inmemory;

import java.util.List;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.runtime.capabilities.subagent.SessionAgentResolver;

/** Agents built in code and handed over as a list: what a program embedding the runtime starts with. */
public final class InMemoryAgentResolver implements SessionAgentResolver {

    private final AgentResolver agents;

    public InMemoryAgentResolver(List<AgentDefinition> agents) {
        this.agents = AgentResolver.of(agents.toArray(AgentDefinition[]::new));
    }

    @Override
    public AgentResolver forSession(Session session) {
        return agents;
    }
}
