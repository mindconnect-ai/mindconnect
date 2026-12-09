package ai.mindconnect.agent.session.builder;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;

/**
 * The tools of a resolver the program handed to the builder, each as the agent's binding shapes it
 * ({@link BoundToolResolver}): what the tool registry of an installation does for its tools. The tools a
 * plugin brings of its own are shaped by {@link BoundPluginToolResolver}.
 */
final class BoundSessionToolResolver implements SessionToolResolver {

    private final SessionToolResolver toolResolver;

    BoundSessionToolResolver(SessionToolResolver toolResolver) {
        this.toolResolver = toolResolver;
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        ToolResolver given = toolResolver.forSession(agent, session);
        return ToolResolver.combined(BoundToolResolver.of(agent.tools(), given), given);
    }
}
