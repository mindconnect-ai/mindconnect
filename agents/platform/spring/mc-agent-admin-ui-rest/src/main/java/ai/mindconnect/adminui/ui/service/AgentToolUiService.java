package ai.mindconnect.adminui.ui.service;

import ai.mindconnect.adminui.service.ToolTestService;
import ai.mindconnect.adminui.ui.component.ToolTestComponent;
import ai.mindconnect.adminui.ui.page.ToolBundleFormPage;
import ai.mindconnect.adminui.ui.page.ToolDetailPage;
import ai.mindconnect.adminui.ui.page.ToolFormPage;
import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The tools of an agent: adding one or a set, looking at one, changing, testing and removing it. Ids are their
 * plain values; an agent or a tool that is not there is {@link DomainException} NOT_FOUND.
 */
public class AgentToolUiService {

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    private final AgentForm form;
    private final AgentDetailView detail;
    private final AgentToolUpdate agentToolUpdate;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;

    public AgentToolUiService(PluginRegistry registry, ToolRegistry toolRegistry, ToolTestService toolTestService,
                              ObjectMapper objectMapper, AgentDetailView detail, JsonMapperFactory json) {
        this.agentManagement = registry.get(AgentManagement.class);
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
        this.agentToolUpdate = AgentToolUpdate.of(registry, detail);
        this.json = json.create();
    }

    public UiPage newToolForm(String idValue) {
        return new ToolFormPage(agent(idValue), null, toolRegistry, detail.derivedTools(), json).render();
    }

    /** The form that adds tools by the set — a group, a subgroup, everything on a connection. */
    public UiPage newToolBundleForm(String idValue) {
        return new ToolBundleFormPage(agent(idValue), bundles()).render();
    }

    /** Skips names the agent already has: adding a group twice must not give the model two of everything. */
    public UiPage addToolBundle(String idValue, Map<String, Object> raw, UserId user) {
        FormBody body = new FormBody(raw);
        List<String> names = bundles().expand(body.strList("bundles"));
        boolean needsApproval = Boolean.TRUE.equals(body.bool("needsApproval"));
        boolean deferred = Boolean.TRUE.equals(body.bool("deferred"));
        ManagedAgent agent = agent(idValue);
        agentToolUpdate.update(agent.id(), tools -> {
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
        return detail.page(idValue, "tools", null, user);
    }

    private ToolBundles bundles() {
        Set<String> derived = detail.derivedTools();
        return ToolBundles.of(toolRegistry, name -> !derived.contains(name));
    }

    public UiPage viewTool(String idValue, String toolIdValue) {
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        ManagedAgent agent = agent(idValue);
        return new ToolDetailPage(agent, tool(agent, toolId), toolRegistry, json).render();
    }

    public UiPage editToolForm(String idValue, String toolIdValue) {
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        ManagedAgent agent = agent(idValue);
        return new ToolFormPage(agent, tool(agent, toolId), toolRegistry, detail.derivedTools(), json).render();
    }

    /** A patch over the page, so its state survives opening and closing the dialog. */
    public UiPatch testToolDialog(String idValue, String toolIdValue) {
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        ManagedAgent agent = agent(idValue);
        return toolTestDialog(agent, tool(agent, toolId), null, null);
    }

    public UiPatch runToolTest(String idValue, String toolIdValue, Map<String, Object> raw) {
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        ManagedAgent agent = agent(idValue);
        ToolBinding tool = tool(agent, toolId);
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

    /**
     * The agent's screen on the new tool, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form.
     *
     * @throws DomainException INVALID for a form value of the wrong shape
     */
    public Object addTool(String idValue, Map<String, Object> raw, UserId user) {
        AgentId id = agent(idValue).id();
        ToolBinding tool;
        try {
            tool = form.newTool(ToolBindingId.random(), new FormBody(raw));
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
        Optional<UiPatch> refused = agentToolUpdate.refusal(tool);
        if (refused.isPresent()) return refused.get();
        agentToolUpdate.update(id, tools -> {
            List<ToolBinding> next = new ArrayList<>(tools);
            next.add(tool);
            return next;
        });
        return detail.page(idValue, "tools", ToolBindingId.ofOrRandom(tool).value(), user);
    }

    /**
     * The agent's screen on the tool, a {@link UiPage}, or a {@link UiPatch} toast that keeps the form.
     *
     * @throws DomainException INVALID for a form value of the wrong shape
     */
    public Object updateTool(String idValue, String toolIdValue, Map<String, Object> raw, UserId user) {
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        ManagedAgent agent = agent(idValue);
        ToolBinding stored = tool(agent, toolId);
        ToolBinding updated;
        try {
            updated = form.tool(stored, new ToolFormPage(agent, stored, toolRegistry, detail.derivedTools(), json)
                    .render(), new FormBody(raw));
        } catch (IllegalArgumentException e) {
            throw DomainException.invalid(e.getMessage());
        }
        Optional<UiPatch> refused = agentToolUpdate.refusal(updated);
        if (refused.isPresent()) return refused.get();
        agentToolUpdate.update(agent.id(), tools -> tools.stream()
                .map(t -> ToolBindingId.ofOrRandom(t).equals(toolId) ? updated : t)
                .toList());
        return detail.page(idValue, "tools", toolId.value(), user);
    }

    public UiPatch deleteTool(String idValue, String toolIdValue, UserId user) {
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        ManagedAgent updated = agentToolUpdate.update(agent(idValue).id(), tools -> tools.stream()
                .filter(t -> !ToolBindingId.ofOrRandom(t).equals(toolId)).toList());
        return detail.of(updated, user).refreshTools();
    }

    private ManagedAgent agent(String idValue) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .orElseThrow(() -> DomainException.notFound("Agent", idValue));
    }

    private static ToolBinding tool(ManagedAgent agent, ToolBindingId toolId) {
        return AgentSetting.tools(agent).stream()
                .filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst()
                .orElseThrow(() -> DomainException.notFound("Tool", toolId.value()));
    }
}
