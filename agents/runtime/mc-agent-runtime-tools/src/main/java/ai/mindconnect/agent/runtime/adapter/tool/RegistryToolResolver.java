package ai.mindconnect.agent.runtime.adapter.tool;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.runtime.api.domain.Session;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.port.out.UserToolRoster;

/**
 * The tools of the tool registry as tools of this runtime. The registry
 * resolves a tool for one agent's entry — its fixed parameters, its own
 * description — and for the user and session of the call, so that is what
 * it is asked with, built from the agent's tool entry and the session; the
 * tool it makes knows its caller from then on.
 *
 * <p>In a session a user chats in, the tools that user keeps in their own
 * account are laid over the agent's: the ones they added are there, the ones
 * they switched off are not, and what they set for one holds. A sub-agent
 * keeps the tools its definition gives it — somebody chose them for a narrow
 * job.
 */
final class RegistryToolResolver implements SessionToolResolver {

    /** Metadata of a session: the directory its tools work in. */
    static final String WORKING_DIRECTORY = "workingDir";
    /** Metadata of a session: further directories its tools may reach. */
    static final String ADDITIONAL_DIRECTORIES = "additionalDirs";

    private final Supplier<ToolRegistry> registered;
    private final Supplier<UserToolRoster> userTools;

    RegistryToolResolver(Supplier<ToolRegistry> registered, Supplier<UserToolRoster> userTools) {
        this.registered = registered;
        this.userTools = userTools;
    }

    @Override
    public ToolResolver forSession(AgentDefinition agent, Session session) {
        return new ToolResolver() {
            @Override
            public List<ToolDefinition> toolDefinition() {
                Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
                return bound(agent, session).stream()
                        .map(tool -> registered.get().resolve(tool, caller))
                        .flatMap(Optional::stream)
                        .map(Tool::definition)
                        .toList();
            }

            @Override
            public Optional<Tool> resolve(String name) {
                return RegistryToolResolver.this.resolve(name, agent, session);
            }
        };
    }

    /**
     * The tools the session's user brought along that the agent does not
     * name itself: whoever puts the offer together adds these, since an
     * offer otherwise holds only what the agent names.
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
                .filter(AgentTool::needsApproval)
                .map(AgentTool::name)
                .toList();
    }

    /** What the agent binds, with the user's own laid over it in a session that user chats in. */
    private List<AgentTool> bound(AgentDefinition agent, Session session) {
        List<AgentTool> named = agent.tools().stream().map(RegistryToolResolver::agentTool).toList();
        if (session.parentId() != null || session.userId() == null) {
            return named;
        }
        return userTools.get().apply(session.userId(), agentId(agent), named).stream()
                .filter(AgentTool::enabled)
                .toList();
    }

    private Optional<Tool> resolve(String toolName, AgentDefinition agent, Session session) {
        Optional<ToolCallScope> caller = Optional.of(scope(agent, session));
        return bound(agent, session).stream().filter(tool -> tool.name().equals(toolName)).findFirst()
                .flatMap(bound -> registered.get().resolve(bound, caller));
    }

    static AgentTool agentTool(ToolBinding binding) {
        return AgentToolBinding.agentTool(binding);
    }

    private static ToolCallScope scope(AgentDefinition agent, Session session) {
        SessionId sessionId = session.id();
        return new ToolCallScope(
                session.userId(),
                sessionId,
                agentId(agent),
                sessionId,
                session.metadata().get(WORKING_DIRECTORY) instanceof String directory ? directory : null,
                session.metadata().get(ADDITIONAL_DIRECTORIES) instanceof List<?> more
                        ? more.stream().map(String::valueOf).toList() : List.of());
    }

    private static AgentId agentId(AgentDefinition agent) {
        return agent.metadata().get(ManagedAgent.AGENT_ID) instanceof String id ? AgentId.of(id) : null;
    }
}
