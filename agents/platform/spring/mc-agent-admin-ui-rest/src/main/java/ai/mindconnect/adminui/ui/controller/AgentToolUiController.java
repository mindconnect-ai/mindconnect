package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.adminui.service.ToolTestService;
import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.adminui.ui.component.ToolTestComponent;
import ai.mindconnect.adminui.ui.page.ToolBundleFormPage;
import ai.mindconnect.adminui.ui.page.ToolDetailPage;
import ai.mindconnect.adminui.ui.page.ToolFormPage;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.service.ToolBundles;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The tools of an agent: adding one or a set, looking at one, changing,
 * testing and removing it. Ids in paths are their plain values.
 */
@RestController
@RequestMapping("/admin/api/agents")
public class AgentToolUiController {

    /** How often a change to an agent's tools is made again when another save came in between. */
    private static final int ATTEMPTS = 3;

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final ToolTestService toolTestService;
    private final AgentForm form;
    private final AgentDetailView detail;
    /** The mapper the tool components write with, made once rather than on every render. */
    private final ObjectMapper json;

    public AgentToolUiController(PluginRegistry registry, ToolRegistry toolRegistry, ToolTestService toolTestService,
                                 ObjectMapper objectMapper, AgentDetailView detail, JsonMapperFactory json) {
        this.agentManagement = registry.get(AgentManagement.class);
        this.toolRegistry = toolRegistry;
        this.toolTestService = toolTestService;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
        this.json = json.create();
    }

    @GetMapping("/{id}/tools/new")
    public ResponseEntity<UiPage> newToolForm(@PathVariable("id") String idValue) {
        return agentManagement.find(AgentId.of(idValue))
                .map(a -> ResponseEntity.ok(new ToolFormPage(a, null, toolRegistry, detail.derivedTools(), json).render()))
                .orElse(ResponseEntity.notFound().build());
    }

    /** The form that adds tools by the set — a group, a subgroup, everything on a connection. */
    @GetMapping("/{id}/tools/new-group")
    public ResponseEntity<UiPage> newToolBundleForm(@PathVariable("id") String idValue) {
        return agentManagement.find(AgentId.of(idValue))
                .map(a -> ResponseEntity.ok(new ToolBundleFormPage(a, bundles()).render()))
                .orElse(ResponseEntity.notFound().build());
    }

    /** Skips names the agent already has: adding a group twice must not give the model two of everything. */
    @PostMapping("/{id}/tools/bundle")
    public ResponseEntity<UiPage> addToolBundle(@PathVariable("id") String idValue,
                                                @RequestBody Map<String, Object> raw,
                                                @CurrentUser UserId user) {
        AgentId id = AgentId.of(idValue);
        FormBody body = new FormBody(raw);
        List<String> names = bundles().expand(body.strList("bundles"));
        boolean needsApproval = Boolean.TRUE.equals(body.bool("needsApproval"));
        boolean deferred = Boolean.TRUE.equals(body.bool("deferred"));
        return agentManagement.find(id)
                .map(a -> {
                    updateTools(id, tools -> {
                        Set<String> present = new java.util.HashSet<>();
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
                })
                .orElse(ResponseEntity.notFound().build());
    }

    private ToolBundles bundles() {
        Set<String> derived = detail.derivedTools();
        return ToolBundles.of(toolRegistry, name -> !derived.contains(name));
    }

    @GetMapping("/{id}/tools/{toolId}")
    public ResponseEntity<UiPage> viewTool(@PathVariable("id") String idValue,
                                           @PathVariable("toolId") String toolIdValue) {
        AgentId id = AgentId.of(idValue);
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        var agentOpt = agentManagement.find(id);
        if (agentOpt.isEmpty()) return ResponseEntity.notFound().build();
        var a    = agentOpt.get();
        var tool = AgentSetting.tools(a).stream().filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst().orElse(null);
        if (tool == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(new ToolDetailPage(a, tool, toolRegistry, json).render());
    }

    @GetMapping("/{id}/tools/{toolId}/edit")
    public ResponseEntity<UiPage> editToolForm(@PathVariable("id") String idValue,
                                               @PathVariable("toolId") String toolIdValue) {
        AgentId id = AgentId.of(idValue);
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        var agentOpt = agentManagement.find(id);
        if (agentOpt.isEmpty()) return ResponseEntity.notFound().build();
        var a    = agentOpt.get();
        var tool = AgentSetting.tools(a).stream().filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst().orElse(null);
        if (tool == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(new ToolFormPage(a, tool, toolRegistry, detail.derivedTools(), json).render());
    }

    /** A patch over the page, so its state survives opening and closing the dialog. */
    @GetMapping("/{id}/tools/{toolId}/test")
    public ResponseEntity<UiPatch> testToolDialog(@PathVariable("id") String idValue,
                                                  @PathVariable("toolId") String toolIdValue) {
        AgentId id = AgentId.of(idValue);
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        var agentOpt = agentManagement.find(id);
        if (agentOpt.isEmpty()) return ResponseEntity.notFound().build();
        var a    = agentOpt.get();
        var tool = AgentSetting.tools(a).stream().filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst().orElse(null);
        if (tool == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok(toolTestDialog(a, tool, null, null));
    }

    @PostMapping("/{id}/tools/{toolId}/test")
    public ResponseEntity<UiPatch> runToolTest(@PathVariable("id") String idValue,
                                               @PathVariable("toolId") String toolIdValue,
                                               @RequestBody Map<String, Object> raw) {
        AgentId id = AgentId.of(idValue);
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        var agentOpt = agentManagement.find(id);
        if (agentOpt.isEmpty()) return ResponseEntity.notFound().build();
        var a    = agentOpt.get();
        var tool = AgentSetting.tools(a).stream().filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst().orElse(null);
        if (tool == null) return ResponseEntity.notFound().build();
        var body = new FormBody(raw);
        String argsJson = body.str("arguments");
        ToolTestService.Result result = toolTestService.test(tool, argsJson);
        return ResponseEntity.ok(toolTestDialog(a, tool, argsJson, result));
    }

    private UiPatch toolTestDialog(ManagedAgent agent, ToolBinding tool,
                                   String previousJson,
                                   ToolTestService.Result result) {
        var component = new ToolTestComponent(agent, tool, toolRegistry, previousJson, result, json);
        UiDialog dialog = UiDialog.of(component.title(), null, component.render());
        dialog.setId("tool-test-dialog");
        return UiPatch.of()
                .patch(UiPatch.Operation.remove("tool-test-dialog"))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    @PostMapping("/{id}/tools")
    public ResponseEntity<?> addTool(@PathVariable("id") String idValue,
                                     @RequestBody Map<String, Object> raw,
                                     @CurrentUser UserId user) {
        AgentId id = AgentId.of(idValue);
        if (agentManagement.find(id).isEmpty()) return ResponseEntity.notFound().build();
        ToolBinding tool;
        try {
            tool = form.newTool(ToolBindingId.random(), new FormBody(raw));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        updateTools(id, tools -> {
            List<ToolBinding> next = new ArrayList<>(tools);
            next.add(tool);
            return next;
        });
        return detail.page(idValue, "tools", ToolBindingId.ofOrRandom(tool).value(), user);
    }

    @PutMapping("/{id}/tools/{toolId}")
    public ResponseEntity<?> updateTool(@PathVariable("id") String idValue,
                                        @PathVariable("toolId") String toolIdValue,
                                        @RequestBody Map<String, Object> raw,
                                        @CurrentUser UserId user) {
        AgentId id = AgentId.of(idValue);
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        var agent = agentManagement.find(id).orElse(null);
        var stored = agent == null ? null : AgentSetting.tools(agent).stream()
                .filter(t -> ToolBindingId.ofOrRandom(t).equals(toolId)).findFirst().orElse(null);
        if (stored == null) return ResponseEntity.notFound().build();
        ToolBinding updated;
        try {
            updated = form.tool(stored, new ToolFormPage(agent, stored, toolRegistry, detail.derivedTools(), json)
                    .render(), new FormBody(raw));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
        updateTools(id, tools -> tools.stream()
                .map(t -> ToolBindingId.ofOrRandom(t).equals(toolId) ? updated : t)
                .toList());
        return detail.page(idValue, "tools", toolId.value(), user);
    }

    @DeleteMapping("/{id}/tools/{toolId}")
    public ResponseEntity<UiPatch> deleteTool(@PathVariable("id") String idValue,
                                              @PathVariable("toolId") String toolIdValue,
                                              @CurrentUser UserId user) {
        AgentId id = AgentId.of(idValue);
        ToolBindingId toolId = ToolBindingId.of(toolIdValue);
        String userId = user.value();
        return agentManagement.find(id)
                .map(a -> {
                    ManagedAgent updated = updateTools(id, tools -> tools.stream()
                            .filter(t -> !ToolBindingId.ofOrRandom(t).equals(toolId)).toList());
                    return ResponseEntity.ok(detail.of(updated, user).refreshTools());
                })
                .orElse(ResponseEntity.notFound().build());
    }

    /** Never drops a tool that was added meanwhile; {@code change} may therefore run more than once. */
    private ManagedAgent updateTools(AgentId id, UnaryOperator<List<ToolBinding>> change) {
        for (int attempt = 1; ; attempt++) {
            ManagedAgent read = agentManagement.find(id).orElseThrow(() -> DomainException.notFound("Agent", id.value()));
            try {
                return agentManagement.update(id, read.version(), stored -> (
                        AgentSetting.withTools(stored, change.apply(AgentSetting.tools(stored)), detail.derivedTools())));
            } catch (ConcurrentModificationException e) {
                if (attempt >= ATTEMPTS) throw e;
            }
        }
    }
}
