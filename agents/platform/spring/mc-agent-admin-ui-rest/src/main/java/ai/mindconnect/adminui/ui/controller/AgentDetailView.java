package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agent.UserId;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.adminui.ui.page.AgentDetailPage;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.chatui.service.SessionOwnership;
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

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.PluginTool;

/**
 * Builds an agent's detail screen for the signed-in user. Saving the agent
 * and changing its tools both answer with it, so the two controllers share
 * this one place that gathers what it shows.
 */
@Component
class AgentDetailView {

    private final AgentManagement agentManagement;
    private final SessionManagement sessionManagement;
    /** The "Memory" tab — what the agent keeps about its users; optional like the memory itself. */
    private final ObjectProvider<MemoryAdminUiController> memoryUi;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;
    private final ToolRegistry toolRegistry;
    private final PluginRegistry registry;
    private final SessionOwnership ownership;

    AgentDetailView(PluginRegistry registry, ObjectProvider<MemoryAdminUiController> memoryUi, JsonMapperFactory json,
                    ToolRegistry toolRegistry) {
        this.toolRegistry = toolRegistry;
        this.registry = registry;
        this.agentManagement = registry.get(AgentManagement.class);
        this.sessionManagement = registry.get(SessionManagement.class);
        this.memoryUi = memoryUi;
        this.json = json.create();
        this.ownership = new SessionOwnership(registry);
    }

    /** Deletes one of the caller's sessions of the agent and answers with the refreshed sessions tab. */
    ResponseEntity<UiPatch> deleteSession(String agentId, String sessionIdValue, UserId user) {
        var sessionId = SessionId.of(sessionIdValue);
        // The tab lists the caller's sessions only; someone else's is answered like a missing one.
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        // Through the management: what else is kept of the session goes with it.
        sessionManagement.delete(sessionId);
        return agentManagement.findAgentById(AgentId.of(agentId))
                .map(a -> ResponseEntity.ok(of(a, user).refreshSessions()))
                .orElse(ResponseEntity.notFound().build());
    }

    /** The screen of the agent with this id, opened on a section and a row of it; not found for no such agent. */
    ResponseEntity<UiPage> page(String agentId, String section, String row, UserId user) {
        return agentManagement.findAgentById(AgentId.of(agentId))
                .map(agent -> ResponseEntity.ok(new AgentDetailPage(agent, user.value(), sessionManagement,
                        section, row, json).memoryTab(memoryTab(agent)).asksByDefault(this::asksByDefault)
                        .availability(BoundToolAvailability.of(toolRegistry, PluginTool.names(registry))).render()))
                .orElse(ResponseEntity.notFound().build());
    }

    /** The agent's screen for the parts that are patched in place: its tools, its sessions. */
    AgentDetailPage of(ManagedAgent agent, UserId user) {
        return new AgentDetailPage(agent, user.value(), sessionManagement, json).memoryTab(memoryTab(agent))
                .asksByDefault(this::asksByDefault)
                .availability(BoundToolAvailability.of(toolRegistry, PluginTool.names(registry)));
    }

    /** The tools the session's plugins offer by themselves, which an agent does not bind. */
    Set<String> derivedTools() {
        return PluginTool.offeredNames(registry);
    }

    /** What the tool says of itself: whether a call asks first where no rule allows it. */
    private boolean asksByDefault(String toolName) {
        return toolRegistry.resolve(ToolBinding.of(toolName), Optional.empty()).map(Tool::needsApproval).orElse(false);
    }

    private UiNode memoryTab(ManagedAgent agent) {
        MemoryAdminUiController memory = memoryUi.getIfAvailable();
        return memory == null ? null : memory.agentTab(agent.id(), AgentSetting.tools(agent)).orElse(null);
    }
}
