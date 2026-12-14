package ai.mindconnect.agent.admin.ui.agent;

import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.admin.tool.ToolTestService;
import ai.mindconnect.agent.admin.ui.route.AgentToolTestRoutes;
import ai.mindconnect.agent.admin.ui.tool.ToolTestComponent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiPatch;

/**
 * Agent screens, Tools tab: the test dialog of an agent's tool, opening it and running the tool
 * with arguments.
 */
@UiEndpoint(name = "AgentToolTest", value = "/admin/agents/{id}/tools",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class AgentToolTestUiService {

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    private final ObjectMapper json;

    public AgentToolTestUiService(ManagementRuntime runtime, ToolRegistry toolRegistry, ToolTestService toolTestService,
                                  JsonMapperFactory json) {
        this.agentManagement = runtime.current().agentManagement();
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.json = json.create();
    }

    @UiGet("/{toolId}/test")
    public UiPatch testDialog(String id, String toolId) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        return toolTestDialog(agent, AgentToolUiService.tool(agent, binding), null, null);
    }

    @UiPost("/{toolId}/test")
    public UiPatch runTest(String id, String toolId, Map<String, Object> raw) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        ToolBinding tool = AgentToolUiService.tool(agent, binding);
        String argsJson = new FormBody(raw).str("arguments");
        ToolTestService.Result result = toolTestService.test(tool, argsJson);
        return toolTestDialog(agent, tool, argsJson, result);
    }

    private UiPatch toolTestDialog(ManagedAgent agent, ToolBinding tool, String previousJson,
                                   ToolTestService.Result result) {
        String toolId = ToolBindingId.ofOrRandom(tool).value();
        String formId = "tool-test-" + toolId;
        String shownJson = previousJson == null || previousJson.isBlank() ? "{}\n" : previousJson;
        return new ToolTestComponent(formId, tool, AgentToolTestRoutes.runTest(formId, agent.id().value(), toolId),
                toolRegistry, shownJson, result, json).dialog();
    }

    private ManagedAgent agent(String idValue) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .orElseThrow(() -> DomainException.notFound("Agent", idValue));
    }
}
