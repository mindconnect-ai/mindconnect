package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.agent.AgentEditingService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.Set;

/**
 * Agent screens, Tools tab: adds, shows, changes and removes an agent's tool bindings, singly or
 * by the set.
 */
@UiEndpoint(name = "AgentTool", value = "/admin/agents/{id}/tools", routes = "ai.mindconnect.agent.admin.ui.route")
public class AgentToolUiService {

    private final ToolRegistry toolRegistry;
    private final AgentFormReader form;
    private final AgentDetailLoader detail;
    private final AgentEditingService agentEditingService;
    private final ObjectMapper json;

    public AgentToolUiService(AgentEditingService agentEditingService, ToolRegistry toolRegistry, ObjectMapper objectMapper,
                              AgentDetailLoader detail, JsonMapperFactory json) {
        this.toolRegistry = toolRegistry;
        this.form = new AgentFormReader(objectMapper);
        this.detail = detail;
        this.agentEditingService = agentEditingService;
        this.json = json.create();
    }

    @UiGet("/new")
    public UiPage newToolForm(String id) {
        return new ToolFormPage(agent(id), null, toolRegistry, detail.derivedTools(), json).render();
    }

    @UiGet("/new-group")
    public UiPage newToolBundleForm(String id) {
        return new ToolBundleFormPage(agent(id), bundles()).render();
    }

    @UiPost("/bundle")
    public UiPage addToolBundle(String id, Map<String, Object> raw, @UiValue UserId user) {
        FormBody body = new FormBody(raw);
        List<String> names = bundles().expand(body.strList("bundles"));
        boolean needsApproval = Boolean.TRUE.equals(body.bool("needsApproval"));
        boolean deferred = Boolean.TRUE.equals(body.bool("deferred"));
        agentEditingService.updateTools(agent(id).id(), tools -> {
            Set<String> present = new HashSet<>();
            tools.forEach(t -> present.add(t.name()));
            List<ToolBinding> next = new ArrayList<>(tools);
            for (String name : names) {
                if (present.add(name)) {
                    next.add(new ToolBinding(name, deferred, Map.of()).withNeedsApproval(needsApproval));
                }
            }
            return next;
        });
        return detail.page(id, "tools", null, user);
    }

    private ToolBundles bundles() {
        Set<String> derived = detail.derivedTools();
        return ToolBundles.of(toolRegistry, name -> !derived.contains(name));
    }

    @UiGet("/{toolId}")
    public UiPage toolDetail(String id, String toolId) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        return new ToolDetailPage(agent, tool(agent, binding), toolRegistry, json).render();
    }

    @UiGet("/{toolId}/edit")
    public UiPage editToolForm(String id, String toolId) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        return new ToolFormPage(agent, tool(agent, binding), toolRegistry, detail.derivedTools(), json).render();
    }

    @UiPost
    public UiResponse addTool(String id, Map<String, Object> raw, @UiValue UserId user) {
        AgentId agentId = agent(id).id();
        ToolBinding tool;
        try {
            tool = form.newTool(ToolBindingId.random(), new FormBody(raw));
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
        return saved(agentId, tools -> {
            List<ToolBinding> next = new ArrayList<>(tools);
            next.add(tool);
            return next;
        }, () -> detail.page(id, "tools", ToolBindingId.ofOrRandom(tool).value(), user));
    }

    @UiPut("/{toolId}")
    public UiResponse updateTool(String id, String toolId, Map<String, Object> raw, @UiValue UserId user) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        ToolBinding stored = tool(agent, binding);
        ToolBinding updated;
        try {
            updated = form.changedTool(stored, new ToolFormPage(agent, stored, toolRegistry, detail.derivedTools(), json)
                    .render(), new FormBody(raw));
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
        return saved(agent.id(), tools -> tools.stream()
                .map(t -> ToolBindingId.ofOrRandom(t).equals(binding) ? updated : t)
                .toList(), () -> detail.page(id, "tools", binding.value(), user));
    }

    @UiDelete("/{toolId}")
    public UiPatch deleteTool(String id, String toolId, @UiValue UserId user) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent updated = agentEditingService.updateTools(agent(id).id(), tools -> tools.stream()
                .filter(t -> !ToolBindingId.ofOrRandom(t).equals(binding)).toList());
        return detail.of(updated, user).refreshTools();
    }

    private UiResponse saved(AgentId agentId, UnaryOperator<List<ToolBinding>> change, Supplier<UiPage> page) {
        try {
            agentEditingService.updateTools(agentId, change);
        } catch (DomainException e) {
            if (!"INVALID".equals(e.code())) throw e;
            return UiResponse.patch(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Tool not saved")));
        }
        return UiResponse.page(page.get());
    }

    private ManagedAgent agent(String idValue) {
        return agentEditingService.getAgent(AgentId.of(idValue));
    }

    static ToolBinding tool(ManagedAgent agent, ToolBindingId toolId) {
        return AgentSetting.tools(agent).stream()
                .filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst()
                .orElseThrow(() -> NotFoundException.of("Tool", toolId.value()));
    }
}
