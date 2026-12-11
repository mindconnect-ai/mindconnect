package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.adminui.ui.route.AgentRoutes;
import ai.mindconnect.adminui.ui.route.AgentToolPickerRoutes;
import ai.mindconnect.adminui.ui.service.AgentDetailView;
import ai.mindconnect.adminui.ui.service.AgentForm;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.chatui.ui.ChatConnections;
import ai.mindconnect.chatui.ui.component.ConnectionChips;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent.ToolState;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * "Choose tools" on an agent's Tools tab: the chat's tool picker over the agent itself. Every tool
 * the registry offers, by group, is Off, On or Search; every click saves at once and redraws the
 * picker and the tool table behind it in place.
 */
@RestController
@RequestMapping(AgentRoutes.API)
public class AgentToolPickerUiController {

    private static final String DIALOG_ID = "tool-picker-dialog";

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final AgentForm form;
    private final AgentDetailView detail;
    private final AgentToolUpdate agentToolUpdate;
    /** Whether the accounts behind each group still work, for whoever opens the picker. */
    private final ConnectionChips connectionChips;

    public AgentToolPickerUiController(PluginRegistry registry, ToolRegistry toolRegistry,
                                       ObjectMapper objectMapper, AgentDetailView detail,
                                       ObjectProvider<ChatConnections> connections) {
        this.agentManagement = registry.get(AgentManagement.class);
        this.toolRegistry = toolRegistry;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
        this.agentToolUpdate = AgentToolUpdate.of(registry, detail);
        this.connectionChips = new ConnectionChips(toolRegistry, connections.getIfAvailable(() -> ChatConnections.NONE));
    }

    /** A patch over the page, so the tool table behind it stays. */
    @GetMapping(AgentToolPickerRoutes.PICKER)
    public ResponseEntity<UiPatch> toolPickerDialog(@PathVariable("id") String idValue,
                                                    @CurrentUser UserId user) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .map(agent -> {
                    UiDialog dialog = UiDialog.of("Tools", null, picker(agent, user));
                    dialog.setId(DIALOG_ID);
                    return ResponseEntity.ok(UiPatch.of()
                            .patch(UiPatch.Operation.remove(DIALOG_ID))
                            .patch(UiPatch.Operation.append("sui-dialogs", dialog)));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping(AgentToolPickerRoutes.PICKER)
    public ResponseEntity<UiPatch> setTool(@PathVariable("id") String idValue,
                                           @RequestParam String tool,
                                           @RequestParam ToolState state,
                                           @CurrentUser UserId user) {
        return set(idValue, List.of(tool), state, user);
    }

    /** Sets the tools the group holds now; one that joins later is not switched by this. */
    @PostMapping(AgentToolPickerRoutes.GROUP)
    public ResponseEntity<UiPatch> setToolGroup(@PathVariable("id") String idValue,
                                                @RequestParam String group,
                                                @RequestParam ToolState state,
                                                @CurrentUser UserId user) {
        return set(idValue, offeredByGroup().getOrDefault(group, Set.of()), state, user);
    }

    private ResponseEntity<UiPatch> set(String idValue, Collection<String> names, ToolState state, UserId user) {
        AgentId id = AgentId.of(idValue);
        if (agentManagement.findAgentById(id).isEmpty()) return ResponseEntity.notFound().build();
        ManagedAgent updated = agentToolUpdate.update(id, tools -> {
            List<ToolBinding> next = new ArrayList<>(tools);
            names.forEach(name -> set(next, name, state));
            return next;
        });
        return ResponseEntity.ok(detail.of(updated, user).refreshTools()
                .patch(UiPatch.Operation.replace(ToolPickerComponent.BODY_ID, picker(updated, user))));
    }

    /**
     * Off removes the tool's bindings; On and Search keep a binding's other settings and only say
     * whether it is deferred. A tool not bound yet gets what "Add custom tool" gives it with the
     * fields left empty.
     */
    private void set(List<ToolBinding> tools, String name, ToolState state) {
        if (state == ToolState.OFF) {
            tools.removeIf(t -> t.name().equals(name));
            return;
        }
        boolean deferred = state == ToolState.SEARCH;
        if (tools.stream().noneMatch(t -> t.name().equals(name))) {
            tools.add(form.newTool(ToolBindingId.random(),
                    new FormBody(Map.of("builtinName", name, "deferred", deferred))));
            return;
        }
        tools.replaceAll(t -> t.name().equals(name) ? new ToolBinding(name, deferred, t.metadata()) : t);
    }

    private UiNode picker(ManagedAgent agent, UserId user) {
        var byGroup = offeredByGroup();
        String agentId = agent.id().value();
        return ToolPickerComponent.node(byGroup, ToolPickerComponent.states(agent),
                ToolPickerComponent.subgroups(toolRegistry, byGroup),
                (tool, state) -> trigger(on(AgentToolPickerUiController.class).setTool(agentId, tool, state, null)),
                (group, state) -> trigger(on(AgentToolPickerUiController.class)
                        .setToolGroup(agentId, group, state, null)),
                connectionChips.forPicker(user, byGroup));
    }

    private Map<String, Set<String>> offeredByGroup() {
        return ToolPickerComponent.offeredByGroup(toolRegistry, detail.derivedTools());
    }
}
