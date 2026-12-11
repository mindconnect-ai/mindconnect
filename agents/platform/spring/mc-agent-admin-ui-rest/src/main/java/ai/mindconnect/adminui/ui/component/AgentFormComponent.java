package ai.mindconnect.adminui.ui.component;

import ai.mindconnect.adminui.ui.view.AgentSetting;
import ai.mindconnect.chatui.ui.UiComponent;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;
import ai.mindconnect.adminui.ui.controller.AgentUiController;

import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiTrigger;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;

/**
 * Create/edit form for an agent definition ({@code null} agent for new). It is
 * handed every agent there is, for the group names and the sub-agent and
 * reviewer candidates.
 */
public final class AgentFormComponent implements UiComponent {

    private final ManagedAgent agent;
    /** Null with {@link #agent}. */
    private final AgentDefinition definition;
    private final LlmConfigService llmConfigService;
    /** The config a new agent starts on; null where the installation has none. */
    private final String defaultModel;
    private final List<ManagedAgent> all;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    /** Null when this host wires no skill store. */
    private final SkillRepository skillRepository;

    public AgentFormComponent(ManagedAgent agent,
                              LlmConfigService llmConfigService,
                              String defaultModel,
                              List<ManagedAgent> all,
                              com.fasterxml.jackson.databind.ObjectMapper objectMapper,
                              SkillRepository skillRepository) {
        this.agent = agent;
        this.definition = agent == null ? null : agent.definition();
        this.llmConfigService = llmConfigService;
        this.defaultModel = defaultModel;
        this.all = all;
        this.objectMapper = objectMapper;
        this.skillRepository = skillRepository;
    }

    @Override
    public String id() {
        return agent == null ? "agent-new" : "agent-" + agent.id().value();
    }

    @Override
    public UiNode render() {
        boolean isNew = agent == null;

        // An agent always names a model: a new one starts on the installation's default config, where there
        // is none on nothing, which saving refuses. One that names a config there is no longer still names it
        // — an option, so the select shows what the agent has.
        List<UiField.Option> llmOptions = new java.util.ArrayList<>();
        String model = isNew ? defaultModel : definition.modelSettings().model();
        if (model == null) llmOptions.add(UiField.Option.of("", "Choose a config"));
        llmConfigService.getConfigs().forEach(c -> llmOptions.add(UiField.Option.of(c.name(), c.label())));
        if (model != null && llmOptions.stream().noneMatch(option -> option.getValue().equals(model))) {
            llmOptions.add(UiField.Option.of(model, model + " (missing)"));
        }

        // Rubrics come from the agents; the seeded ones and the current one are always
        // offered, so opening the form cannot silently refile the agent.
        java.util.SortedSet<String> groupNames = new java.util.TreeSet<>(
                List.of("assistants", "sub-agents", "utilities", AgentSetting.REVIEWER_GROUP));
        all.forEach(other -> groupNames.add(AgentSetting.group(other)));
        if (!isNew) groupNames.add(AgentSetting.group(agent));
        List<UiField.Option> groupOptions = groupNames.stream()
                .map(g -> UiField.Option.of(g, ToolCatalogComponent.displayGroup(g)))
                .toList();

        List<String> reviewers = isNew ? List.of() : ResponseReviewPlugin.reviewersOf(definition);
        List<String> subAgents = isNew ? List.of() : definition.subAgents();
        List<UiField.Option> reviewerOptions = candidates(
                other -> AgentSetting.REVIEWER_GROUP.equals(AgentSetting.group(other)), reviewers);
        List<UiField.Option> subAgentOptions = candidates(other -> AgentMetadata.callable(other.definition()), subAgents);

        // A form title cannot carry an icon: a header-only list does, and the form stays untitled.
        var header = UiList.of(id() + "-header",
                        isNew ? "New Agent" : "Edit Agent: " + definition.name())
                .icon(isNew ? AgentSetting.DEFAULT_ICON : AgentSetting.icon(agent));

        String skillsMode = isNew ? AgentSetting.ALL : AgentSetting.skillsMode(definition);
        List<String> skillNames = isNew ? List.of() : definition.skills().orElse(List.of());
        var form = UiForm.of(id(), null)
                .field(UiField.text("name", "Name", isNew ? null : definition.name())
                        .asEditable().asRequired())
                // The save is refused if the agent was saved since this version.
                .field(UiField.hidden("version",
                        isNew ? "0" : Long.toString(agent.version())))
                .field(UiField.textarea("description", "Description", isNew ? null : definition.description())
                        .asEditable())
                // js/group-picker.js adds a button for naming a new group.
                .field(UiField.select("group", "Group",
                        isNew ? AgentSetting.DEFAULT_GROUP : AgentSetting.group(agent), groupOptions)
                        .asEditable())
                // A Lucide name; js/icon-picker.js grows a searchable grid out of this field.
                .field(UiField.text("icon", "Icon", isNew ? null : agent.icon().orElse(null))
                        .asEditable()
                        .placeholder("bot, telescope, wand-sparkles, …")
                        .hint("Shown next to the agent in the list, the chat and the history"))
                .field(UiField.textarea("systemPrompt", "System Prompt",
                        isNew ? null : definition.instructions())
                        .asEditable())
                .field(UiField.textarea("welcomeMessage", "Welcome Message",
                        isNew ? null : agent.welcomeMessage().orElse(null))
                        .asEditable())
                .field(UiField.select("llmConfigName", "LLM Config", model == null ? "" : model, llmOptions)
                        .asEditable())
                .field(UiField.number("maxIterations", "Max Iterations",
                        isNew ? AgentDefinition.DEFAULT_MAX_ROUNDS : definition.maxRounds())
                        .asEditable()
                        .hint("Tool-call rounds per turn; at the cap the agent answers in one last call without "
                                + "tools (" + AgentDefinition.DEFAULT_MAX_ROUNDS + " for a new agent, raise to 30+ "
                                + "for deep research)"))
                .field(UiField.number(MAX_TOOL_RESULT_CHARS, "Max tool result chars",
                        isNew ? null : definition.metadata().get(ToolResultPlugin.MAX_RESULT_CHARS))
                        .asEditable()
                        .hint("How many characters of one tool result the model is shown at a time (blank: "
                                + ToolResultPlugin.DEFAULT_PAGE_CHARS + "). A longer result ends with a line "
                                + "saying how to read on with fetch_tool_result; the chat keeps it whole. "
                                + "A tool can have a limit of its own in the Tools tab"))
                // An agent without a setting shows the default as a placeholder: saved untouched, it still has none.
                .field(UiField.textarea(MEMORY_CONFIG, "Memory (JSON)", isNew ? null : memoryJson())
                        .asEditable()
                        .placeholder("{\"strategy\": \"compact\"}")
                        .hint("How the history is fitted into the model's context. \"strategy\": compact "
                                + "(default — the newest turns that fit, what is left out is summarised first), "
                                + "window (as compact, without the summary), full, none (only the turn "
                                + "underway: for a stateless helper). Also \"maxConversationRatio\" "
                                + "(share of the context window, 0.8), \"maxMessages\" (window only), "
                                + "\"summaryPlacement\": system_prompt or user_message. "
                                + "Blank: no setting of its own, the default applies — today "
                                + "{\"strategy\": \"compact\"}"))
                .field(UiField.select(SKILLS_MODE, "Skills", skillsMode, List.of(
                                UiField.Option.of("NONE", "None"),
                                UiField.Option.of("ALL", "All skills"),
                                UiField.Option.of("SPECIFIC", "Specific skills")))
                        .asEditable()
                        .hint("None: neither the skill tool nor a word about skills in the prompt. "
                                + "All: every skill the installation, the user and the project have, "
                                + "one added later included. Specific: only the ones ticked below")
                        .onChange(UiTrigger.api("POST", skillsFieldUrl(), id())))
                .field(skillsField(skillsMode, skillNames))
                // Not orderable: the sub-agents are a set.
                .field(UiField.multiselect("subAgents", "Sub-agents",
                        subAgents, subAgentOptions)
                        .asCheckboxes()
                        .asEditable()
                        .hint("The agents this one may hand work to. Naming any gives it run_agent, "
                                + "run_agents and list_agents; naming none leaves it without"))
                .field(UiField.bool(AgentMetadata.CALLABLE, "Callable by other agents",
                        isNew || AgentMetadata.callable(definition))
                        .asEditable()
                        .hint("Off for agents the host calls on its own, like a title generator "
                                + "or a summarizer: they are not offered as a sub-agent and "
                                + "run_agent refuses them"))
                // Orderable: the reviewers run in the order they stand in.
                .field(UiField.multiselect("responseReviewers", "Response Reviewers",
                        reviewers, reviewerOptions)
                        .orderable()
                        .asEditable()
                        .hint("Agents that review and may rewrite the response, in order. "
                                + "Offered: the agents in the '" + AgentSetting.REVIEWER_GROUP
                                + "' group — file an agent there to make it a candidate"))
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(isNew
                                ? trigger(on(AgentUiController.class).create(null, null), id())
                                : trigger(on(AgentUiController.class).update(agent.id().value(), null, null), id())))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .onClick(isNew
                                ? trigger(on(AgentUiController.class).list(null))
                                : trigger(on(AgentUiController.class).detail(agent.id().value(), null, null, null))))
                .link(UiLink.of("back", "/admin/agents", "← Back to Agents"));

        return UiStack.of(id() + "-page").child(header).child(form);
    }

    /**
     * What the agent already names, in stored order, then every other
     * {@code eligible} agent by name. A named entry stays whatever its
     * eligibility now — one there is no agent of any more marked as missing —
     * so changing the list never drops it unseen; deprecated agents and the
     * agent itself are not offered.
     */
    private List<UiField.Option> candidates(java.util.function.Predicate<ManagedAgent> eligible,
                                            List<String> alreadyNamed) {
        java.util.Set<String> existing = all.stream().map(other -> other.definition().name())
                .collect(java.util.stream.Collectors.toSet());
        var names = new java.util.LinkedHashSet<String>();
        alreadyNamed.stream().filter(n -> !isSelf(n)).forEach(names::add);
        all.stream()
                .filter(other -> !isSelf(other.definition().name()))
                .filter(other -> other.status() != ManagedAgent.Status.DEPRECATED)
                .filter(eligible)
                .map(other -> other.definition().name())
                .sorted()
                .forEach(names::add);
        return names.stream().map(n -> UiField.Option.of(n, existing.contains(n) ? n : n + " (missing)")).toList();
    }

    private boolean isSelf(String name) {
        return agent != null && definition.name().equals(name);
    }

    public static final String SKILLS_MODE = "skillsMode";

    public static final String MEMORY_CONFIG = "memoryConfig";

    /** The form field for the agent's page of a tool result; the tool form has a field of the stored name. */
    public static final String MAX_TOOL_RESULT_CHARS = "maxToolResultChars";

    /** The mode a form submitted, or {@link AgentSetting#ALL} for anything it did not name. */
    public static String skillsMode(String raw) {
        String mode = raw == null ? "" : raw.trim().toUpperCase(java.util.Locale.ROOT);
        return AgentSetting.NONE.equals(mode) || AgentSetting.SPECIFIC.equals(mode) ? mode : AgentSetting.ALL;
    }

    private String skillsFieldUrl() {
        return "/admin/api/agents/skills-field" + (agent == null ? "" : "?id=" + agent.id().value());
    }

    /**
     * Every skill the catalog knows plus the {@code ticked} ones it no longer
     * does; hidden unless the mode is SPECIFIC. Hidden, it still submits, and
     * the config drops the names.
     */
    public UiField skillsField(String mode, List<String> ticked) {
        List<String> picked = ticked == null ? List.of() : ticked;
        java.util.SortedSet<String> names = new java.util.TreeSet<>(picked);
        if (skillRepository != null) {
            skillRepository.findAll().stream().filter(Skill::enabled).map(Skill::name).forEach(names::add);
        }
        UiField field = UiField.multiselect("skills", "Skills to load", picked,
                        names.stream().map(name -> UiField.Option.of(name, name)).toList())
                .asCheckboxes()
                .asEditable()
                .hint("The skills this agent may load — none ticked is none");
        return AgentSetting.SPECIFIC.equals(mode) ? field : field.<UiField>hidden();
    }

    /** The agent's own setting; {@code null} for none. */
    private String memoryJson() {
        if (!(definition.metadata().get(MemoryPlugin.MEMORY) instanceof java.util.Map<?, ?> memory)) {
            return null;
        }
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(memory);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            // Not blank: a blank field saved would take the setting away.
            throw new IllegalStateException("The memory setting of " + definition.name() + " cannot be shown", e);
        }
    }
}
