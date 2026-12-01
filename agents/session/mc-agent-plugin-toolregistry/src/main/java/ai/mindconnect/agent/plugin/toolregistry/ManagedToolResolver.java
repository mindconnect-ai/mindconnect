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
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.UserToolSource;

/**
 * A session's tools from the installation's registry, resolved for the agent's entry and the
 * caller. In a user's own session the user's tool choices are laid over the agent's; a sub-agent
 * keeps its own, since somebody chose them for a narrow job.
 */
final class ManagedToolResolver implements SessionToolResolver {

    private final Supplier<ToolRegistry> registered;
    private final Supplier<UserToolSource> userTools;

    ManagedToolResolver(Supplier<ToolRegistry> registered, Supplier<UserToolSource> userTools) {
        this.registered = registered;
        this.userTools = userTools;
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinitions() {
                Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
                return bound(agent, session).stream()
                        .map(tool -> registered.get().resolve(tool, caller))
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

    /**
     * The tools the session's user brought along that the agent does not name itself; they must be
     * added to the offer, which otherwise holds only what the agent names.
     */
    List<ToolDefinition> added(AgentDefinition agent, Session session) {
        Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
        return bound(agent, session).stream()
                .filter(tool -> !agent.uses(tool.name()))
                .map(tool -> registered.get().resolve(tool, caller))
                .flatMap(Optional::stream)
                .map(Tool::definition)
                .toList();
    }

    /** The tools of the session's user that ask before they run although the agent's entry does not. */
    List<String> asking(AgentDefinition agent, Session session) {
        return bound(agent, session).stream()
                .filter(ToolBinding::needsApproval)
                .map(ToolBinding::name)
                .toList();
    }

    /** What the agent binds, with the user's own laid over it in a session that user chats in. */
    private List<ToolBinding> bound(AgentDefinition agent, Session session) {
        if (session.parentId().isPresent() || session.userId() == null) {
            return agent.tools();
        }
        return userTools.get().apply(session.userId(), agentId(agent), agent.tools());
    }

    private Optional<Tool> resolve(String toolName, AgentDefinition agent, Session session) {
        Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
        return bound(agent, session).stream().filter(tool -> tool.name().equals(toolName)).findFirst()
                .flatMap(bound -> registered.get().resolve(bound, caller));
    }

    private static ToolCallScope scope(AgentDefinition agent, Session session) {
        ToolCallScope scope = ToolCallScope.ofSession(session.userId(), session.id(), session.workingDirectory(),
                session.additionalDirectories());
        AgentId agentId = agentId(agent);
        return agentId == null ? scope : scope.forAgent(agentId);
    }

    private static AgentId agentId(AgentDefinition agent) {
        return agent.metadata().get(AgentDefinition.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
