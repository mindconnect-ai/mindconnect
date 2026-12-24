package ai.mindconnect.agent.chat.ui.tool;

import ai.mindconnect.agent.api.service.subagent.SubAgentTestRunner;
import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.component.ChatSubAgentTestComponent;
import ai.mindconnect.agent.chat.ui.component.ChatSubAgentsComponent;
import ai.mindconnect.agent.chat.ui.route.ChatToolRoutes;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPatch;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Chat UI: the pickers that switch the chat's tools and sub-agents, redrawing the composer's counts, and
 * the dialog that tests a sub-agent.
 */
public final class ChatToolDialog {

    private final ChatAgentCopyEditor agentCopyEditor;
    private final ChatComposer composer;
    private final ChatSetup setup;
    private final AgentManagement agentManagement;
    private final SubAgentTestRunner subAgentTestRunner;

    public ChatToolDialog(ChatAgentCopyEditor agentCopyEditor, ChatComposer composer, ChatSetup setup,
                          AgentManagement agentManagement, SubAgentTestRunner subAgentTestRunner) {
        this.agentCopyEditor = agentCopyEditor;
        this.composer = composer;
        this.setup = setup;
        this.agentManagement = agentManagement;
        this.subAgentTestRunner = subAgentTestRunner;
    }

    public UiPatch toolsDialog(ManagedSession session) {
        return DialogPatch.open(ChatShellComponent.DIALOG_ID, "Tools", toolsPicker(session));
    }

    public UiPatch setTool(ManagedSession session, String tool, ToolState state) {
        var chosen = ChatAgentCopyEditor.selection(agentCopyEditor.effective(session));
        ChatAgentCopyEditor.apply(chosen, tool, state);
        var saved = agentCopyEditor.replaceTools(session, chosen, null);
        return afterChange(saved, ToolPickerComponent.BODY_ID, toolsPicker(saved));
    }

    public UiPatch setToolGroup(ManagedSession session, String group, ToolState state) {
        var chosen = ChatAgentCopyEditor.selection(agentCopyEditor.effective(session));
        setup.toolCatalog().byGroup().getOrDefault(group, Set.of())
                .forEach(tool -> ChatAgentCopyEditor.apply(chosen, tool, state));
        var saved = agentCopyEditor.replaceTools(session, chosen, null);
        return afterChange(saved, ToolPickerComponent.BODY_ID, toolsPicker(saved));
    }

    public UiPatch subAgentsDialog(ManagedSession session) {
        return DialogPatch.open(ChatShellComponent.DIALOG_ID, "Sub-agents", subAgentsPicker(session));
    }

    public UiPatch setSubAgent(ManagedSession session, String agent, boolean on) {
        var effective = agentCopyEditor.effective(session);
        var subAgents = new LinkedHashSet<>(ChatAgent.subAgents(effective));
        if (on) {
            subAgents.add(agent);
        } else {
            subAgents.removeIf(agent::equalsIgnoreCase);
        }
        var saved = agentCopyEditor.replaceTools(session, ChatAgentCopyEditor.selection(effective), List.copyOf(subAgents));
        return afterChange(saved, ChatSubAgentsComponent.BODY_ID, subAgentsPicker(saved));
    }

    public Optional<UiPatch> subAgentTestDialog(SessionId sessionId, String agent) {
        return agentManagement.findAgentByName(agent).map(def -> DialogPatch.open(ChatShellComponent.DIALOG_ID,
                "Test " + def.definition().name(), ChatSubAgentTestComponent.node(sessionId, def, null, null)));
    }

    public Optional<UiPatch> testSubAgent(ManagedSession session, String agent, String message) {
        return agentManagement.findAgentByName(agent).map(def -> {
            var result = message == null || message.isBlank()
                    ? ChatSubAgentTestComponent.Result.failed("Type a message first.", 0)
                    : ChatSubAgentTestComponent.Result.of(subAgentTestRunner.run(session, def, message.strip()));
            return UiPatch.of().patch(UiPatch.Operation.replace(ChatSubAgentTestComponent.BODY_ID,
                    ChatSubAgentTestComponent.node(session.id(), def, message, result)));
        });
    }

    private UiNode toolsPicker(ManagedSession session) {
        var byGroup = setup.toolCatalog().byGroup();
        String id = session.id().value();
        return ToolPickerComponent.node(byGroup, ToolPickerComponent.states(agentCopyEditor.effective(session)),
                setup.toolCatalog().subgroups(byGroup),
                (tool, state) -> ChatToolRoutes.setTool(id, tool, state),
                (group, state) -> ChatToolRoutes.setToolGroup(id, group, state),
                setup.connectionChipComponent().forPicker(session.userId(), byGroup));
    }

    private UiNode subAgentsPicker(ManagedSession session) {
        var effective = agentCopyEditor.effective(session);
        return ChatSubAgentsComponent.node(session.id(), delegatableAgents(effective),
                Set.copyOf(ChatAgent.subAgents(effective)));
    }

    private List<ManagedAgent> delegatableAgents(ManagedAgent effective) {
        return agentManagement.getAgents().stream()
                .filter(a -> a.status() != ManagedAgent.Status.DEPRECATED)
                .filter(a -> AgentMetadata.callable(a.definition()))
                .filter(a -> !a.id().equals(effective.id()))
                .toList();
    }

    private UiPatch afterChange(ManagedSession saved, String bodyId, UiNode body) {
        return UiPatch.of()
                .patch(UiPatch.Operation.replace(bodyId, body))
                .patch(composer.refresh(saved));
    }
}
