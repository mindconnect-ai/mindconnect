package ai.mindconnect.agent.admin.ui.service;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiPut;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.agent.admin.ui.page.ToolBundleFormPage;
import ai.mindconnect.agent.admin.ui.page.ToolDetailPage;
import ai.mindconnect.agent.admin.ui.page.ToolFormPage;
import ai.mindconnect.agent.admin.ui.view.AgentSetting;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.api.service.AgentService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.chat.ui.rest.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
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
 * The tools of an agent: adding one or a set, looking at one, changing and removing it; testing one is
 * {@link AgentToolTestUiService}. Ids are their plain values; an agent or a tool that is not there is
 * {@link DomainException} NOT_FOUND.
 */
@UiEndpoint(name = "AgentTool", value = "/admin/api/agents/{id}/tools", routes = "ai.mindconnect.agent.admin.ui.route")
public class AgentToolUiService {

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final AgentForm form;
    private final AgentDetailView detail;
    private final AgentService agentService;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;

    public AgentToolUiService(PluginRegistry registry, ToolRegistry toolRegistry, ObjectMapper objectMapper,
                              AgentDetailView detail, JsonMapperFactory json) {
        this.agentManagement = registry.get(AgentManagement.class);
        this.toolRegistry = toolRegistry;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
        this.agentService = new AgentService(registry);
        this.json = json.create();
    }

    @UiGet("/new")
    public UiPage newToolForm(String id) {
        return new ToolFormPage(agent(id), null, toolRegistry, detail.derivedTools(), json).render();
    }

    /** The form that adds tools by the set — a group, a subgroup, everything on a connection. */
    @UiGet("/new-group")
    public UiPage newToolBundleForm(String id) {
        return new ToolBundleFormPage(agent(id), bundles()).render();
    }

    /** Skips names the agent already has: adding a group twice must not give the model two of everything. */
    @UiPost("/bundle")
    public UiPage addToolBundle(String id, Map<String, Object> raw, @UiValue UserId user) {
        FormBody body = new FormBody(raw);
        List<String> names = bundles().expand(body.strList("bundles"));
        boolean needsApproval = Boolean.TRUE.equals(body.bool("needsApproval"));
        boolean deferred = Boolean.TRUE.equals(body.bool("deferred"));
        agentService.changeTools(agent(id).id(), null, tools -> {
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
    public UiPage viewTool(String id, String toolId) {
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

    /**
     * The agent's screen on the new tool, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form.
     *
     * @throws DomainException INVALID for a form value of the wrong shape
     */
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

    /**
     * The agent's screen on the tool, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form.
     *
     * @throws DomainException INVALID for a form value of the wrong shape
     */
    @UiPut("/{toolId}")
    public UiResponse updateTool(String id, String toolId, Map<String, Object> raw, @UiValue UserId user) {
        ToolBindingId binding = ToolBindingId.of(toolId);
        ManagedAgent agent = agent(id);
        ToolBinding stored = tool(agent, binding);
        ToolBinding updated;
        try {
            updated = form.tool(stored, new ToolFormPage(agent, stored, toolRegistry, detail.derivedTools(), json)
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
        ManagedAgent updated = agentService.changeTools(agent(id).id(), null, tools -> tools.stream()
                .filter(t -> !ToolBindingId.ofOrRandom(t).equals(binding)).toList());
        return detail.of(updated, user).refreshTools();
    }

    /**
     * The page {@code page} makes once the tools are as {@code change} makes them of the stored ones; a tool
     * the agent cannot be saved with keeps the form with a toast that says why.
     */
    private UiResponse saved(AgentId agentId, UnaryOperator<List<ToolBinding>> change, Supplier<UiPage> page) {
        try {
            agentService.changeTools(agentId, null, change);
        } catch (DomainException e) {
            if (!"INVALID".equals(e.code())) throw e;
            return UiResponse.patch(UiPatch.of().toast(UiToast.error(e.getMessage()).title("Tool not saved")));
        }
        return UiResponse.page(page.get());
    }

    private ManagedAgent agent(String idValue) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .orElseThrow(() -> DomainException.notFound("Agent", idValue));
    }

    /** The agent's tool with this id; also the test dialog's lookup. */
    static ToolBinding tool(ManagedAgent agent, ToolBindingId toolId) {
        return AgentSetting.tools(agent).stream()
                .filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst()
                .orElseThrow(() -> DomainException.notFound("Tool", toolId.value()));
    }
}
