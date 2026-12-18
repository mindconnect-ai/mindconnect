package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatSettingsComponent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.tool.domain.ToolBindingId;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.ToolPickerComponent.ToolState;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Chat UI: changes the chat's own copy of its agent — agent, model and prompt in the settings, tools and
 * sub-agents in the pickers — and leaves the stored agent as it is.
 */
public final class ChatAgentCopyEditor {

    private static final Logger log = LoggerFactory.getLogger(ChatAgentCopyEditor.class);
    private static final String CHAT_GROUP = "assistants";

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final ChatSetup setup;
    private final DefaultChat defaultChat;

    public ChatAgentCopyEditor(SessionManagement sessionManagement, AgentManagement agentManagement, ChatSetup setup,
                         DefaultChat defaultChat) {
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
        this.setup = setup;
        this.defaultChat = defaultChat;
    }

    public ManagedAgent effective(ManagedSession chat) {
        return ChatAgent.effective(sessionManagement, agentManagement, chat);
    }

    public UiPatch settingsDialog(ManagedSession session) {
        var effective = effective(session);
        AgentId agentId = boundAgentId(session);
        var form = new ChatSettingsComponent(session.id(), defaultChat.pickableConfigs(ChatAgent.model(effective)),
                selectableAgents(agentId), ChatAgent.model(effective), agentId,
                effective.definition().instructions()).render();
        return DialogPatch.open(ChatShellComponent.DIALOG_ID, ChatSettingsComponent.TITLE, form);
    }

    public UiPatch settingsAgentPicked(ManagedSession session, FormBody body) {
        String agentId = body.str("agentId");
        ManagedAgent picked = agentId == null || agentId.isBlank() ? null
                : agentManagement.findAgentById(AgentId.of(agentId)).orElse(null);
        var effective = effective(session);
        AgentId bound = boundAgentId(session);
        var values = ChatSettingsComponent.valuesFor(picked, bound,
                new ChatSettingsComponent.Values(ChatAgent.model(effective), effective.definition().instructions()),
                new ChatSettingsComponent.Values(
                        orKeep(body.str("llmConfigName"), ChatAgent.model(effective)),
                        orKeep(body.str("systemPrompt"), effective.definition().instructions())));
        var form = new ChatSettingsComponent(session.id(), defaultChat.pickableConfigs(values.llmConfigName()),
                selectableAgents(bound), values.llmConfigName(), ChatAgent.id(picked), values.systemPrompt());
        return UiPatch.of().patch(UiPatch.Operation.replace(form.id(), form.render()));
    }

    public ManagedSession applySettings(ManagedSession session, FormBody body) {
        String agentId = body.str("agentId");
        var def = agentId == null || agentId.isBlank() ? null
                : agentManagement.findAgentById(AgentId.of(agentId))
                        .orElseThrow(() -> new IllegalArgumentException("No such agent: " + agentId));
        var applied = ChatSettingsComponent.applied(def, boundAgentId(session), effective(session),
                new ChatSettingsComponent.Values(body.str("llmConfigName"), body.str("systemPrompt")));
        if (applied.switchTo() != null) {
            sessionManagement.useAgent(session.id(), applied.switchTo());
        }
        if (applied.changed() != null) {
            change(session, applied.changed(), applied.changed().definition());
        }
        return sessionManagement.getSession(session.id());
    }

    public Optional<ManagedSession> forkOnCurrentAgent(ManagedSession session) {
        AgentId bound = boundAgentId(session);
        if (bound == null) {
            return Optional.empty();
        }
        var forked = sessionManagement.useAgent(sessionManagement.fork(session.id()).id(), bound);
        log.info("Chat {} continued as {} on the current agent", session.id(), forked.id());
        return Optional.of(forked);
    }

    public ManagedSession replaceTools(ManagedSession session, Map<String, Boolean> chosen, List<String> subAgents) {
        var effective = effective(session);
        var changed = ChatAgent.withTools(effective.definition(), pickTools(effective, chosen));
        if (subAgents != null) {
            changed = changed.withSubAgents(subAgents);
        }
        if (!changed.equals(effective.definition())) {
            change(session, effective, changed);
        }
        return sessionManagement.getSession(session.id());
    }

    public static LinkedHashMap<String, Boolean> selection(ManagedAgent def) {
        var out = new LinkedHashMap<String, Boolean>();
        def.definition().tools().forEach(t -> out.putIfAbsent(t.name(), t.deferred()));
        return out;
    }

    public static void apply(Map<String, Boolean> chosen, String tool, ToolState state) {
        switch (state) {
            case OFF -> chosen.remove(tool);
            case ON -> chosen.put(tool, false);
            case SEARCH -> chosen.put(tool, true);
        }
    }

    private void change(ManagedSession chat, ManagedAgent effective, AgentDefinition changed) {
        sessionManagement.changeAgent(chat.id(), effective.id() == null ? changed
                : ChatAgent.identified(effective.withDefinition(changed)).definition());
    }

    private List<ToolBinding> pickTools(ManagedAgent def, Map<String, Boolean> chosen) {
        var byName = def.definition().tools().stream().collect(Collectors.toMap(
                ToolBinding::name, t -> t, (a, b) -> a));
        var known = setup.toolCatalog().registered();
        var picked = new LinkedHashMap<String, ToolBinding>();
        for (var t : def.definition().tools()) {
            if (!known.contains(t.name())) {
                picked.put(t.name(), t);
            }
        }
        chosen.forEach((n, deferred) -> {
            if (!known.contains(n)) {
                return;
            }
            var bound = byName.get(n);
            if (bound == null) {
                bound = ToolBindingId.entry(n);
            }
            picked.put(n, bound.deferred() == deferred ? bound : new ToolBinding(bound.name(), deferred, bound.metadata()));
        });
        return List.copyOf(picked.values());
    }

    private static AgentId boundAgentId(ManagedSession session) {
        boolean deleted = session.agent().flatMap(SessionAgent::outdated)
                .filter(SessionAgent.Outdated.AGENT_DELETED::equals).isPresent();
        return deleted ? null : session.agentId().orElse(null);
    }

    private List<ManagedAgent> selectableAgents(AgentId currentAgentId) {
        return agentManagement.getAgents().stream()
                .filter(a -> a.status() != ManagedAgent.Status.DEPRECATED)
                .filter(a -> CHAT_GROUP.equals(ChatAgent.group(a)) || ChatAgent.id(a).equals(currentAgentId))
                .toList();
    }

    private static String orKeep(String submitted, String current) {
        return submitted == null || submitted.isBlank() ? current : submitted;
    }
}
