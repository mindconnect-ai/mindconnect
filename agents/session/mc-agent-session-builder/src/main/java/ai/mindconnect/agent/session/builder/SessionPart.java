package ai.mindconnect.agent.session.builder;

import java.util.ArrayList;
import ai.mindconnect.plugin.Setting;
import java.util.function.Supplier;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.loop.adapter.llm.LlmModel;
import ai.mindconnect.agent.loop.builder.LoopAdapterFactory;
import ai.mindconnect.agent.loop.builder.ModelChoice;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.api.port.out.InputGuard;
import ai.mindconnect.agent.session.api.port.out.OutputGuard;
import ai.mindconnect.agent.session.api.port.out.ApprovalMemory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What a program said to {@link SessionRuntimeBuilder}, with the defaults for what it left out:
 * sessions in memory, tools allowed unless a rule says otherwise, one fixed namespace, instructions
 * read as written. {@link SessionRuntimeFactory} makes the runtime from it.
 */
final class SessionPart {

    final List<AgentDefinition> agents = new ArrayList<>();
    final List<Tool> tools = new ArrayList<>();
    final List<SessionToolResolver> toolResolvers = new ArrayList<>();
    final List<SkillDefinition> skills = new ArrayList<>();
    final List<SkillResolver> skillResolvers = new ArrayList<>();
    final List<AgentResolver> agentResolvers = new ArrayList<>();
    final List<InputGuard> inputGuards = new ArrayList<>();
    final List<OutputGuard> outputGuards = new ArrayList<>();
    final List<PermissionRule> permissionRules = new ArrayList<>();
    final List<Plugin> plugins = new ArrayList<>();
    final Set<Class<? extends Plugin>> left = new HashSet<>();
    /** What was made here or handed over and may be closed: the runtime closes it with itself. */
    final List<AutoCloseable> owned = new ArrayList<>();
    final List<LlmConfig> configs = new ArrayList<>();
    LlmChatGateway chatGateway;
    ModelGateway modelGateway;
    String defaultModel;
    PromptRenderer promptRenderer = (template, variables) -> template;
    ApprovalMemory approvalMemory;
    PluginRegistry registry;
    /** Values of plugins' settings given in code; set on the registry before anything is installed. */
    final Map<Setting<?>, Object> settingValues = new LinkedHashMap<>();
    final Map<String, Supplier<?>> promptVariables = new LinkedHashMap<>();

    /** The way the model was given, to be checked before the runtime is made. */
    ModelChoice modelChoice() {
        return new ModelChoice(configs, chatGateway, defaultModel, modelGateway);
    }

    /**
     * The model as the plugins that provide it, made the way it was given; one made from configs is
     * closed with the runtime. None where none was given and a plugin is to provide it.
     */
    List<Plugin> modelPlugin() {
        ModelChoice choice = modelChoice();
        if (modelGateway != null) return SessionAdapterFactory.modelGateway(modelGateway);
        if (chatGateway != null) return SessionAdapterFactory.llmChat(chatGateway);
        if (configs.isEmpty()) return List.of();
        LlmModel model = LoopAdapterFactory.llmModel(configs, choice.defaultConfig());
        owned.add(model);
        return SessionAdapterFactory.modelGateway(model);
    }
}
