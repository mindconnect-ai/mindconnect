package ai.mindconnect.agent.admin.ui.agent;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.PluginTool;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Agent screens: gathers what an agent's detail page shows, for the agent, tool and tool picker UI
 * services.
 */
public class AgentDetailLoader {

    private final AgentManagement agentManagement;
    private final SessionManagement sessionManagement;
    private final UserMemoryAdminUiService memoryTabService;
    private final ObjectMapper toolJson;
    private final ToolRegistry toolRegistry;
    private final Supplier<List<PluginTool>> pluginTools;
    private final SessionOwnership ownership;

    public AgentDetailLoader(ManagementRuntime runtime, Supplier<List<PluginTool>> pluginTools,
                             UserMemoryAdminUiService memoryTabService, JsonMapperFactory json,
                             ToolRegistry toolRegistry, SessionOwnership ownership) {
        this.toolRegistry = toolRegistry;
        this.pluginTools = pluginTools;
        this.ownership = ownership;
        this.agentManagement = runtime.current().agentManagement();
        this.sessionManagement = runtime.current().sessionManagement();
        this.memoryTabService = memoryTabService;
        this.toolJson = json.create();
    }

    public UiPage page(String agentId, String section, String row, UserId user) {
        return detailPage(findAgent(agentId), user, section, row).render();
    }

    public AgentDetailPage of(ManagedAgent agent, UserId user) {
        return detailPage(agent, user, null, null);
    }

    public ManagedAgent findAgent(String agentId) {
        return agentManagement.findAgentById(AgentId.of(agentId))
                .orElseThrow(() -> DomainException.notFound("Agent", agentId));
    }

    public Set<String> derivedTools() {
        return pluginToolNames(tool -> !tool.bindable());
    }

    private Set<String> pluginToolNames(Predicate<PluginTool> which) {
        return pluginTools.get().stream().filter(which).map(PluginTool::name).collect(Collectors.toUnmodifiableSet());
    }

    private AgentDetailPage detailPage(ManagedAgent agent, UserId user, String section, String row) {
        return new AgentDetailPage(agent, user.value(), sessionManagement, section, row, toolJson)
                .memoryTab(memoryTab(agent))
                .asksByDefault(this::asksByDefault)
                .availability(BoundToolAvailability.of(toolRegistry, pluginToolNames(tool -> true)));
    }

    private boolean asksByDefault(String toolName) {
        return toolRegistry.resolve(ToolBinding.of(toolName), Optional.empty()).map(Tool::needsApproval).orElse(false);
    }

    private UiNode memoryTab(ManagedAgent agent) {
        return memoryTabService.agentTab(agent.id(), AgentSetting.tools(agent)).orElse(null);
    }

    public UiPatch deleteSession(String agentId, String sessionId, UserId user) {
        ownership.openForWriting(SessionId.of(sessionId), user)
                .orElseThrow(() -> DomainException.notFound("Session", sessionId)).delete();
        return of(findAgent(agentId), user).refreshSessions();
    }
}
