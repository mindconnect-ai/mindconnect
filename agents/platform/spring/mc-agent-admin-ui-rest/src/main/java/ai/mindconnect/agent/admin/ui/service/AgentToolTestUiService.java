package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.agent.admin.service.ToolTestService;
import ai.mindconnect.agent.admin.ui.component.ToolTestComponent;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * The test dialog of an agent's tool: open it, run the tool with arguments. An agent or a tool that is not there is
 * {@link DomainException} NOT_FOUND.
 */
@UiEndpoint(name = "AgentToolTest", value = "/admin/api/agents/{id}/tools",
        routes = "ai.mindconnect.agent.admin.ui.route")
public class AgentToolTestUiService {

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    /** The mapper the test component writes with, made once rather than on every render. */
    private final ObjectMapper json;

    public AgentToolTestUiService(PluginRegistry registry, ToolRegistry toolRegistry, ToolTestService toolTestService,
                                  JsonMapperFactory json) {
        this.agentManagement = registry.get(AgentManagement.class);
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.json = json.create();
    }

    /** A patch over the page, so its state survives opening and closing the dialog. */
    @UiGet("/{toolId}/test")
    public UiPatch testToolDialog(String id, String toolId) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        return toolTestDialog(agent, AgentToolUiService.tool(agent, binding), null, null);
    }

    @UiPost("/{toolId}/test")
    public UiPatch runToolTest(String id, String toolId, Map<String, Object> raw) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        ToolBinding tool = AgentToolUiService.tool(agent, binding);
        String argsJson = new FormBody(raw).str("arguments");
        ToolTestService.Result result = toolTestService.test(tool, argsJson);
        return toolTestDialog(agent, tool, argsJson, result);
    }

    private UiPatch toolTestDialog(ManagedAgent agent, ToolBinding tool, String previousJson,
                                   ToolTestService.Result result) {
        var component = new ToolTestComponent(agent, tool, toolRegistry, previousJson, result, json);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId("tool-test-dialog");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("tool-test-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    private ManagedAgent agent(String idValue) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .orElseThrow(() -> DomainException.notFound("Agent", idValue));
    }
}
