package ai.mindconnect.agent.plugin.toolregistry;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;

/**
 * A session's tools from the installation's registry, resolved for the agent's bindings and the
 * caller. The agent is the one the turn runs as, the user's own tools included.
 */
final class ManagedToolResolver implements SessionToolResolver {

    private final Supplier<ToolRegistry> registered;

    ManagedToolResolver(Supplier<ToolRegistry> registered) {
        this.registered = registered;
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
                return agent.tools().stream()
                        .map(tool -> registered.get().resolve(new ToolRequest(tool, caller)))
                        .flatMap(Optional::stream)
                        .map(Tool::definition)
                        .toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return ManagedToolResolver.this.resolve(name, agent, session);
            }
        };
    }

    private Optional<Tool> resolve(String toolName, AgentDefinition agent, Session session) {
        Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
        return agent.binding(toolName)
                .flatMap(bound -> registered.get().resolve(new ToolRequest(bound, caller)));
    }

    private static ToolCallScope scope(AgentDefinition agent, Session session) {
        ToolCallScope scope = ToolCallScope.ofSession(session.userId(), session.id(), session.directories());
        AgentId agentId = agentId(agent);
        return agentId == null ? scope : scope.forAgent(agentId);
    }

    static AgentId agentId(AgentDefinition agent) {
        return agent.metadata().get(AgentDefinition.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
