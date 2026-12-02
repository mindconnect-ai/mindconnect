package ai.mindconnect.chatui.ui.component;

import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.chatui.ui.controller.ChatUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiText;

import java.util.ArrayList;
import java.util.List;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

/**
 * Who answers in this chat, as a dialog over the running conversation: an
 * agent, a model, a prompt. Three fields, in the order they overrule each
 * other.
 *
 * <p>The agent field can be empty: a chat may be its own agent, assembled from
 * the two fields below it.
 *
 * <p>Tools and sub-agents are switched behind the composer's "+"
 * ({@link ChatToolsPickerComponent}, {@link ChatSubAgentsComponent}); the
 * closing line says so.
 */
public final class ChatSettingsComponent implements UiComponent {

    private final SessionId sessionId;
    private final List<LlmConfig> llmConfigs;
    private final List<ManagedAgent> agents;
    private final String currentLlmConfigName;
    private final AgentId currentAgentId;
    /** What this chat runs on today — the agent's prompt, or its own override. */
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

    /**
     * What Apply does.
     *
     * @param referTo the agent the chat refers to from now on; {@code null} to leave that as it is
     * @param own     the definition the chat runs on as its own, under the agent it was taken from;
     *                {@code null} when the chat follows {@code referTo}
     */
    public record Applied(AgentId referTo, ManagedAgent own) { }

    /**
     * The picked agent is referred to while the form says what that agent says. A model or a prompt
     * that differs makes the chat's definition its own: the picked agent's when it is another one, else
     * the one the chat runs on, each with what the form changed.
     *
     * @param picked    the agent picked, {@code null} for none
     * @param bound     the agent the chat refers to now, {@code null} for none
     * @param effective what the chat runs on now
     * @param submitted what the fields hold; a blank field keeps what the agent has
     */
    public static Applied applied(ManagedAgent picked, AgentId bound, ManagedAgent effective, Values submitted) {
        if (picked != null && !differs(submitted.systemPrompt(), picked.definition().instructions())
                && !differs(submitted.llmConfigName(), ChatAgent.model(picked))) {
            return new Applied(picked.id(), null);
        }
        boolean another = picked != null && !ChatAgent.id(picked).equals(bound);
        ManagedAgent base = another ? picked : effective;
        ManagedAgent own = base.withDefinition(ChatAgent.withPromptAndModel(base.definition(),
                orKeep(submitted.systemPrompt(), base.definition().instructions()),
                orKeep(submitted.llmConfigName(), ChatAgent.model(base))));
        return new Applied(another ? picked.id() : null, own);
    }

    private static boolean differs(String submitted, String agentsOwn) {
        return submitted != null && !submitted.isBlank() && !submitted.strip().equals(String.valueOf(agentsOwn).strip());
    }

    private static String orKeep(String submitted, String current) {
        return submitted == null || submitted.isBlank() ? current : submitted;
    }

    /**
     * What the model and the prompt field show once an agent is picked in the
     * dialog, so they say what Apply will do: a different agent takes over
     * with its own model and prompt; the chat's current agent shows what the
     * chat runs on now; the chat's own settings keep what the fields hold,
     * since those two then are the chat's.
     *
     * @param picked    the agent picked, {@code null} for none
     * @param current   the chat's own values today
     * @param submitted what the fields held when the pick changed
     */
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
                        .onClick(trigger(on(ChatUiController.class).closeDialog())))
                .<UiForm>withCssClass("chat-settings-form");
    }

    /**
     * The agent, first because it overrules the other two: picking a different
     * one hands the chat over completely. A chat that changed anything runs on
     * settings of its own and is shown on the first entry: there is no agent
     * it still follows.
     */
    private UiField agentField() {
        List<UiField.Option> options = new ArrayList<>();
        options.add(UiField.Option.of("", "— this chat's own settings: the model and prompt below —"));
        agents.forEach(a -> options.add(UiField.Option.of(a.id().value(), label(a))));
        return UiField.select("agentId", "Agent",
                        currentAgentId == null ? "" : currentAgentId.value(), options)
                .asEditable()
                // Picking one redraws the form with that agent's model and prompt,
                // so the fields below never show a prompt Apply would not use.
                .onChange(trigger(on(ChatUiController.class)
                        .settingsAgentPicked(sessionId.value(), null, null), id()))
                .hint("An agent brings its own prompt, model and tools. Switch to a different "
                        + "one and it takes over. Change the model or the prompt below and this "
                        + "chat keeps its own settings: what is changed on the agent later no "
                        + "longer reaches it");
    }

    /** An agent reads as what it is for, not just what it is called. */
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
        // An agent that names no model runs on the installation's: a select would show the first config
        // instead, and Apply untouched would make the chat's settings its own, with that config.
        if (currentLlmConfigName == null || currentLlmConfigName.isBlank()) {
            options.add(UiField.Option.of("", "Installation default"));
        }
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
