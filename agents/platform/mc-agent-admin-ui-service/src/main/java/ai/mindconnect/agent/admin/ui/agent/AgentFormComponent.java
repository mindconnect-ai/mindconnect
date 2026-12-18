package ai.mindconnect.agent.admin.ui.agent;

import ai.mindconnect.agent.admin.ui.common.CollapsibleGroup;
import ai.mindconnect.agent.plugin.llm.AgentVoiceSetting;
import ai.mindconnect.agent.admin.ui.route.AgentRoutes;
import ai.mindconnect.agent.ui.shared.UiComponent;
import ai.mindconnect.agent.session.domain.AgentMetadata;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.plugin.memory.MemoryPlugin;
import ai.mindconnect.agent.plugin.review.ResponseReviewPlugin;
import ai.mindconnect.agent.plugin.toolresult.ToolResultPlugin;

import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmConfigType;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiFieldGroup;
import ai.mindconnect.ui.model.UiForm;
import ai.mindconnect.ui.model.UiLink;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiStack;

import java.util.List;

/**
 * Agent screens: the create/edit form of an agent definition, with group, sub-agent and reviewer
 * candidates from all agents, and the voice section with the agent's speech configs and greeting.
 */
public final class AgentFormComponent implements UiComponent {

    private final ManagedAgent agent;
    private final AgentDefinition definition;
    private final LlmConfigService llmConfigService;
    private final String defaultModel;
    private final List<ManagedAgent> all;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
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

        List<LlmConfig> configs = llmConfigService.getConfigs();
        List<UiField.Option> llmOptions = new java.util.ArrayList<>();
        String model = isNew ? defaultModel : definition.modelSettings().model();
        if (model == null) llmOptions.add(UiField.Option.of("", "Choose a config"));
        configs.forEach(c -> llmOptions.add(UiField.Option.of(c.name(), c.label())));
        if (model != null && llmOptions.stream().noneMatch(option -> option.getValue().equals(model))) {
            llmOptions.add(UiField.Option.of(model, model + " (missing)"));
        }

        java.util.SortedSet<String> groupNames = new java.util.TreeSet<>(
                List.of("assistants", "sub-agents", "utilities", AgentSetting.REVIEWER_GROUP));
        all.forEach(other -> groupNames.add(AgentSetting.group(other)));
        if (!isNew) groupNames.add(AgentSetting.group(agent));
        List<UiField.Option> groupOptions = groupNames.stream()
                .map(g -> UiField.Option.of(g, CollapsibleGroup.displayGroup(g)))
                .toList();

        List<String> reviewers = isNew ? List.of() : ResponseReviewPlugin.reviewersOf(definition);
        List<String> subAgents = isNew ? List.of() : definition.subAgents();
        List<UiField.Option> reviewerOptions = candidates(
                other -> AgentSetting.REVIEWER_GROUP.equals(AgentSetting.group(other)), reviewers);
        List<UiField.Option> subAgentOptions = candidates(other -> AgentMetadata.callable(other.definition()), subAgents);

        var header = UiList.of(id() + "-header",
                        isNew ? "New Agent" : "Edit Agent: " + definition.name())
                .icon(isNew ? AgentSetting.DEFAULT_ICON : AgentSetting.icon(agent));

        String skillsMode = isNew ? AgentSetting.ALL : AgentSetting.skillsMode(definition);
        List<String> skillNames = isNew ? List.of() : definition.skills().orElse(List.of());
        var form = UiForm.of(id(), null)
                .field(UiField.text("name", "Name", isNew ? null : definition.name())
                        .asEditable().asRequired())
                .field(UiField.hidden("version",
                        isNew ? "0" : Long.toString(agent.version())))
                .field(UiField.textarea("description", "Description", isNew ? null : definition.description())
                        .asEditable())
                .field(UiField.select("group", "Group",
                        isNew ? AgentSetting.DEFAULT_GROUP : AgentSetting.group(agent), groupOptions)
                        .asEditable())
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
                        .onChange(AgentRoutes.skillsField(id(), agent == null ? null : agent.id().value())))
                .field(skillsField(skillsMode, skillNames))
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
                .field(UiField.bool(Indexing.METADATA_KEY, "Add uploaded files to the search index",
                        !isNew && Indexing.ofAgent(definition.metadata()) == Indexing.SEARCH_INDEX)
                        .asEditable()
                        .hint("Recommended for agents that work with large documents: a file attached in a chat "
                                + "is also indexed for vector_search, which needs an embedding model. Off: the "
                                + "agent reads it with the document tools"))
                .field(UiField.multiselect("responseReviewers", "Response Reviewers",
                        reviewers, reviewerOptions)
                        .orderable()
                        .asEditable()
                        .hint("Agents that review and may rewrite the response, in order. "
                                + "Offered: the agents in the '" + AgentSetting.REVIEWER_GROUP
                                + "' group — file an agent there to make it a candidate"))
                .content(voiceGroup(configs))
                .action(UiAction.primary("save", "Save").icon("save")
                        .onClick(isNew
                                ? AgentRoutes.create(id())
                                : AgentRoutes.update(id(), agent.id().value())))
                .action(UiAction.secondary("cancel", "Cancel").icon("cancel")
                        .onClick(isNew
                                ? AgentRoutes.list(null)
                                : AgentRoutes.detail(agent.id().value(), null, null)))
                .link(UiLink.of("back", AgentListPage.NAVIGATE, "← Back to Agents"));

        return UiStack.of(id() + "-page").child(header).child(form);
    }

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

    private UiFieldGroup voiceGroup(List<LlmConfig> configs) {
        AgentVoiceSetting voice = agent == null ? AgentVoiceSetting.of()
                : AgentVoiceSetting.ofAgent(definition.metadata());
        return UiFieldGroup.of(id() + "-voice", "Voice")
                .hint("The LLM configs a voice conversation with this agent transcribes and speaks with; the chat's "
                        + "dictation transcribes with its speech-to-text config too. Default: the installation's")
                .field(UiField.select(AgentVoiceSetting.SPEECH_TO_TEXT, "Speech to text", orEmpty(voice.speechToText()),
                                speechOptions(configs, LlmConfigType.SPEECH_TO_TEXT, voice.speechToText()))
                        .asEditable())
                .field(UiField.select(AgentVoiceSetting.TEXT_TO_SPEECH, "Text to speech", orEmpty(voice.textToSpeech()),
                                speechOptions(configs, LlmConfigType.TEXT_TO_SPEECH, voice.textToSpeech()))
                        .asEditable())
                .field(UiField.textarea(AgentVoiceSetting.GREETING, "Greeting", orEmpty(voice.greeting()))
                        .asEditable()
                        .hint("Spoken when a voice conversation opens, before the user says anything. Empty: none"));
    }

    private static List<UiField.Option> speechOptions(List<LlmConfig> configs, LlmConfigType type, String chosen) {
        List<UiField.Option> options = new java.util.ArrayList<>();
        options.add(UiField.Option.of("", "Default"));
        AgentVoiceSetting.configsOfType(configs, type).forEach(c -> options.add(UiField.Option.of(c.name(), c.label())));
        if (chosen != null && options.stream().noneMatch(option -> option.getValue().equals(chosen))) {
            options.add(UiField.Option.of(chosen, chosen + " (missing)"));
        }
        return options;
    }

    private static String orEmpty(String name) {
        return name == null ? "" : name;
    }

    private boolean isSelf(String name) {
        return agent != null && definition.name().equals(name);
    }

    public static final String SKILLS_MODE = "skillsMode";

    public static final String MEMORY_CONFIG = "memoryConfig";

    public static final String MAX_TOOL_RESULT_CHARS = "maxToolResultChars";

    public static String skillsMode(String raw) {
        String mode = raw == null ? "" : raw.trim().toUpperCase(java.util.Locale.ROOT);
        return AgentSetting.NONE.equals(mode) || AgentSetting.SPECIFIC.equals(mode) ? mode : AgentSetting.ALL;
    }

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

    private String memoryJson() {
        if (!(definition.metadata().get(MemoryPlugin.MEMORY) instanceof java.util.Map<?, ?> memory)) {
            return null;
        }
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(memory);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("The memory setting of " + definition.name() + " cannot be shown", e);
        }
    }
}
