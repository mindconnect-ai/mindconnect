package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.UserId;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.agent.admin.ui.page.AgentDetailPage;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.admin.ui.view.AgentSetting;

/**
 * Builds an agent's detail screen for the signed-in user. Saving the agent
 * and changing its tools both answer with it, so the two controllers share
 * this one place that gathers what it shows.
 */
public class AgentDetailView {

    private final AgentManagement agentManagement;
    private final SessionManagement sessionManagement;
    /** Optional: draws the "Memory" tab of an agent — what it keeps about its users. */
    private final Supplier<Optional<MemoryAdminUiService>> memory;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;
    private final ToolRegistry toolRegistry;
    private final PluginRegistry registry;
    private final SessionOwnership ownership;

    public AgentDetailView(PluginRegistry registry, Supplier<Optional<MemoryAdminUiService>> memory,
                           JsonMapperFactory json, ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
        this.registry = registry;
        this.agentManagement = registry.get(AgentManagement.class);
        this.sessionManagement = registry.get(SessionManagement.class);
        this.memory = memory;
        this.json = json.create();
        this.ownership = new SessionOwnership(registry);
    }

    /**
     * Deletes one of the caller's sessions of the agent and answers with the refreshed sessions tab.
     *
     * @throws DomainException NOT_FOUND for someone else's session, or no such agent
     */
    public UiPatch deleteSession(String agentId, String sessionIdValue, UserId user) {
        var sessionId = SessionId.of(sessionIdValue);
        // The tab lists the caller's sessions only; someone else's is answered like a missing one.
        if (ownership.owned(sessionId, user).isEmpty()) {
            throw DomainException.notFound("Session", sessionIdValue);
        }
        // Through the management: what else is kept of the session goes with it.
        sessionManagement.delete(sessionId);
        return agentManagement.findAgentById(AgentId.of(agentId))
                .map(a -> of(a, user).refreshSessions())
                .orElseThrow(() -> DomainException.notFound("Agent", agentId));
    }

    /**
     * The screen of the agent with this id, opened on a section and a row of it.
     *
     * @throws DomainException NOT_FOUND for no such agent
     */
    public UiPage page(String agentId, String section, String row, UserId user) {
        return agentManagement.findAgentById(AgentId.of(agentId))
                .map(agent -> new AgentDetailPage(agent, user.value(), sessionManagement,
                        section, row, json).memoryTab(memoryTab(agent)).asksByDefault(this::asksByDefault)
                        .availability(BoundToolAvailability.of(toolRegistry, PluginTool.names(registry))).render())
                .orElseThrow(() -> DomainException.notFound("Agent", agentId));
    }

    /** The agent's screen for the parts that are patched in place: its tools, its sessions. */
    public AgentDetailPage of(ManagedAgent agent, UserId user) {
        return new AgentDetailPage(agent, user.value(), sessionManagement, json).memoryTab(memoryTab(agent))
                .asksByDefault(this::asksByDefault)
                .availability(BoundToolAvailability.of(toolRegistry, PluginTool.names(registry)));
    }

    /** The tools the session's plugins offer by themselves, which an agent does not bind. */
    public Set<String> derivedTools() {
        return PluginTool.offeredNames(registry);
    }

    /** What the tool says of itself: whether a call asks first where no rule allows it. */
    private boolean asksByDefault(String toolName) {
        return toolRegistry.resolve(ToolBinding.of(toolName), Optional.empty()).map(Tool::needsApproval).orElse(false);
    }

    private UiNode memoryTab(ManagedAgent agent) {
        return memory.get().flatMap(tab -> tab.agentTab(agent.id(), AgentSetting.tools(agent))).orElse(null);
    }
}
