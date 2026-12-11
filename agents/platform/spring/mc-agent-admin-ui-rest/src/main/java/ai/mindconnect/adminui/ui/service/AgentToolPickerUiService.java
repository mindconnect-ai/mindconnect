package ai.mindconnect.adminui.ui.service;

import ai.mindconnect.adminui.ui.route.AgentToolPickerRoutes;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.chatui.ui.ChatConnections;
import ai.mindconnect.chatui.ui.component.ConnectionChips;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent;
import ai.mindconnect.chatui.ui.component.ToolPickerComponent.ToolState;
import ai.mindconnect.chatui.ui.controller.FormBody;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.model.UiDialog;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * "Choose tools" on an agent's Tools tab: the chat's tool picker over the agent itself. Every tool
 * the registry offers, by group, is Off, On or Search; every click saves at once and redraws the
 * picker and the tool table behind it in place. An agent that is not there is {@link DomainException} NOT_FOUND.
 */
public class AgentToolPickerUiService {

    private static final String DIALOG_ID = "tool-picker-dialog";

    private final AgentManagement agentManagement;
    private final ToolRegistry toolRegistry;
    private final AgentForm form;
    private final AgentDetailView detail;
    private final AgentToolUpdate agentToolUpdate;
    /** Whether the accounts behind each group still work, for whoever opens the picker. */
    private final ConnectionChips connectionChips;

    /** @param connections optional: without them no group shows whether its accounts work */
    public AgentToolPickerUiService(PluginRegistry registry, ToolRegistry toolRegistry, ObjectMapper objectMapper,
                                    AgentDetailView detail, Supplier<Optional<ChatConnections>> connections) {
        this.agentManagement = registry.get(AgentManagement.class);
        this.toolRegistry = toolRegistry;
        this.form = new AgentForm(objectMapper);
        this.detail = detail;
        this.agentToolUpdate = AgentToolUpdate.of(registry, detail);
        this.connectionChips = new ConnectionChips(toolRegistry, connections.get().orElse(ChatConnections.NONE));
    }

    /** A patch over the page, so the tool table behind it stays. */
    public UiPatch toolPickerDialog(String idValue, UserId user) {
        UiDialog dialog = UiDialog.of("Tools", null, picker(agent(idValue), user));
        dialog.setId(DIALOG_ID);
        return UiPatch.of()
                .patch(UiPatch.Operation.remove(DIALOG_ID))
                .patch(UiPatch.Operation.append("sui-dialogs", dialog));
    }

    public UiPatch setTool(String idValue, String tool, ToolState state, UserId user) {
        return set(idValue, List.of(tool), state, user);
    }

    /** Sets the tools the group holds now; one that joins later is not switched by this. */
    public UiPatch setToolGroup(String idValue, String group, ToolState state, UserId user) {
        return set(idValue, offeredByGroup().getOrDefault(group, Set.of()), state, user);
    }

    private UiPatch set(String idValue, Collection<String> names, ToolState state, UserId user) {
        ManagedAgent updated = agentToolUpdate.update(agent(idValue).id(), tools -> {
            List<ToolBinding> next = new ArrayList<>(tools);
            names.forEach(name -> set(next, name, state));
            return next;
        });
        return detail.of(updated, user).refreshTools()
                .patch(UiPatch.Operation.replace(ToolPickerComponent.BODY_ID, picker(updated, user)));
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
                (tool, state) -> AgentToolPickerRoutes.setTool(agentId, tool, state.name()),
                (group, state) -> AgentToolPickerRoutes.setToolGroup(agentId, group, state.name()),
                connectionChips.forPicker(user, byGroup));
    }

    private Map<String, Set<String>> offeredByGroup() {
        return ToolPickerComponent.offeredByGroup(toolRegistry, detail.derivedTools());
    }

    private ManagedAgent agent(String idValue) {
        return agentManagement.findAgentById(AgentId.of(idValue))
                .orElseThrow(() -> DomainException.notFound("Agent", idValue));
    }
}
