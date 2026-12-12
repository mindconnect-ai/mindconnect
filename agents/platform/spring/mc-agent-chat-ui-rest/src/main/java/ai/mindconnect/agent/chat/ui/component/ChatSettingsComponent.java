package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiText;

import java.util.ArrayList;
import java.util.List;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

/** Chat UI: the settings dialog that picks who answers in a chat — agent, model and prompt — and what Apply changes. */
public final class ChatSettingsComponent implements UiComponent {

    private final SessionId sessionId;
    private final List<LlmConfig> llmConfigs;
    private final List<ManagedAgent> agents;
    private final String currentLlmConfigName;
    private final AgentId currentAgentId;
    private final String currentSystemPrompt;

    public ChatSettingsComponent(SessionId sessionId, List<LlmConfig> llmConfigs,
                                 List<ManagedAgent> agents,
                                 String currentLlmConfigName, AgentId currentAgentId,
                                 String currentSystemPrompt) {
        this.sessionId = sessionId;
        this.llmConfigs = llmConfigs;
        this.agents = agents;
        this.currentLlmConfigName = currentLlmConfigName;
        this.currentAgentId = currentAgentId;
        this.currentSystemPrompt = currentSystemPrompt;
    }

    @Override
    public String id() {
        return "chat-settings-" + sessionId.value();
    }

    public static final String TITLE = "Agent, model & prompt";

    public record Values(String llmConfigName, String systemPrompt) { }

    public record Applied(AgentId switchTo, ManagedAgent changed) { }

    public static Applied applied(ManagedAgent picked, AgentId current, ManagedAgent effective, Values submitted) {
        boolean another = picked != null && !ChatAgent.id(picked).equals(current);
        ManagedAgent base = another ? picked : effective;
        ManagedAgent changed = base.withDefinition(ChatAgent.withPromptAndModel(base.definition(),
                orKeep(submitted.systemPrompt(), base.definition().instructions()),
                orKeep(submitted.llmConfigName(), ChatAgent.model(base))));
        return new Applied(another ? picked.id() : null,
                changed.definition().equals(base.definition()) ? null : changed);
    }

    private static String orKeep(String submitted, String current) {
        return submitted == null || submitted.isBlank() ? current : submitted;
    }

    public static Values valuesFor(ManagedAgent picked, AgentId currentAgentId, Values current, Values submitted) {
        if (picked == null) return submitted;
        if (ChatAgent.id(picked).equals(currentAgentId)) return current;
        return new Values(ChatAgent.model(picked), picked.definition().instructions());
    }

    @Override
    public UiForm render() {
        return UiForm.of(id(), null)
                .field(agentField())
                .field(modelField())
                .field(promptField())
                .content(UiText.of(id() + "-elsewhere",
                                "Tools and sub-agents are switched in the composer's “+” menu.")
                        .withCssClass("chat-settings-elsewhere"))
                .action(UiAction.primary("apply", "Apply").icon("save")
                        .onClick(trigger(on(ChatUiController.class)
                                .applySettings(sessionId.value(), null, null), id())))
                .action(UiAction.secondary("cancel", "Cancel")
                        .onClick(DialogPatch.close(ChatShellComponent.DIALOG_ID)))
                .<UiForm>withCssClass("chat-settings-form");
    }

    private UiField agentField() {
        List<UiField.Option> options = new ArrayList<>();
        options.add(UiField.Option.of("", "— no stored agent: the model and prompt below —"));
        agents.forEach(a -> options.add(UiField.Option.of(a.id().value(), label(a))));
        return UiField.select("agentId", "Agent",
                        currentAgentId == null ? "" : currentAgentId.value(), options)
                .asEditable()
                .onChange(trigger(on(ChatUiController.class)
                        .settingsAgentPicked(sessionId.value(), null, null), id()))
                .hint("An agent brings its own prompt, model and tools. Switch to a different "
                        + "one and it takes over, as it is now. The model and the prompt below change "
                        + "this chat alone; the agent stays as it is, and so does this chat when the "
                        + "agent is changed later");
    }

    private static String label(ManagedAgent agent) {
        String description = agent.definition().description();
        if (description == null || description.isBlank()) {
            return agent.definition().name();
        }
        String trimmed = description.strip();
        if (trimmed.length() > 70) {
            trimmed = trimmed.substring(0, 69).strip() + "…";
        }
        return agent.definition().name() + " — " + trimmed;
    }

    private UiField modelField() {
        List<UiField.Option> options = new ArrayList<>();
        llmConfigs.forEach(c -> options.add(UiField.Option.of(c.name(), c.label())));
        return UiField.select("llmConfigName", "Model", currentLlmConfigName, options)
                .asEditable()
                .hint("Provider, key and context window come with the config");
    }

    private UiField promptField() {
        return UiField.textarea("systemPrompt", "System prompt", currentSystemPrompt)
                .asEditable()
                .hint("Starts as the agent's own. Edit it and this chat alone uses yours — "
                        + "the agent, its tools and the agents it may call stay as they are");
    }
}
