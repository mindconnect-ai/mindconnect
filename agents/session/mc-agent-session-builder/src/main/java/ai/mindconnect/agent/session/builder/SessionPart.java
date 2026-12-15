package ai.mindconnect.agent.session.builder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.adapter.tool.ToolRegistryResolver;
import ai.mindconnect.agent.loop.builder.ModelChoice;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.session.port.out.ApprovalMemory;
import ai.mindconnect.agent.session.port.out.InputGuard;
import ai.mindconnect.agent.session.port.out.OutputGuard;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.service.UnavailableToolWarning;
import ai.mindconnect.llm.gateway.port.in.LlmChatGateway;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What a program said to {@link SessionRuntimeBuilder}, with the defaults for what it left out:
 * sessions in memory, a tool that changes things asking unless a rule says otherwise, one fixed namespace, instructions
 * read as written. {@link SessionRuntimeFactory} makes the runtime from it.
 */
final class SessionPart {

    final List<AgentDefinition> agents = new ArrayList<>();
    final List<Tool> tools = new ArrayList<>();
    final List<SessionToolResolver> toolResolvers = new ArrayList<>();
    /** The built-in tools, each made once the registry can say what their settings are. */
    final List<Function<PluginRegistry, SessionToolResolver>> builtInTools = new ArrayList<>();
    final List<SkillDefinition> skills = new ArrayList<>();
    final List<SkillResolver> skillResolvers = new ArrayList<>();
    final List<AgentResolver> agentResolvers = new ArrayList<>();
    final List<InputGuard> inputGuards = new ArrayList<>();
    final List<OutputGuard> outputGuards = new ArrayList<>();
    final List<PermissionRule> permissionRules = new ArrayList<>();
    final List<Plugin> plugins = new ArrayList<>();
    /** Where the stores keep their files; {@code null} keeps every store in memory unless a setting says otherwise. */
    Path dataDirectory;
    final Set<Class<? extends Plugin>> left = new HashSet<>();
    /** What was made here or handed over and may be closed: the runtime closes it with itself. */
    final List<AutoCloseable> owned = new ArrayList<>();
    final List<LlmConfig> configs = new ArrayList<>();
    LlmChatGateway chatGateway;
    ModelGateway modelGateway;
    String defaultModel;
    /** Null: a plugin may provide one, else instructions are read as written. */
    PromptRenderer promptRenderer;
    ApprovalMemory approvalMemory;
    /** The registry the runtime is installed in: the host's, or one of the runtime's own. */
    PluginRegistry registry = new DefaultPluginRegistry();
    /** Where the settings not given in code come from; none: every such setting has its default. */
    SettingSource settingSource;
    /** Of {@link #plugins}, those a builder that builds on this one adds as the runtime's own, not the host's. */
    final Set<Plugin> runtimePlugins = Collections.newSetFromMap(new IdentityHashMap<>());
    /** The registry with every setting given, once it is made: the one the runtime is installed in. */
    PluginRegistry settled;
    /** Values of plugins' settings given in code; set on the registry before anything is installed. */
    final Map<Setting<?>, Object> settingValues = new LinkedHashMap<>();
    /** Typed settings given in code, in the order given; set on the registry before anything is installed. */
    final List<TypedSetting> typedSettings = new ArrayList<>();
    final Map<String, Supplier<?>> promptVariables = new LinkedHashMap<>();

    /**
     * The built-in tools, made at the start with the settings the registry holds for them and closed
     * with the runtime; in a session they work in its working directory when it has one and reach its
     * additional directories.
     */
    void addTools(BuiltInTools tools) {
        builtInTools.add(registry -> {
            // One warning per runtime for a tool an agent names and neither these nor the tool registry can make.
            registry.provideDefault(UnavailableToolWarning.class, UnavailableToolWarning::new);
            ToolRegistryResolver resolver = tools.resolver(registry::setting, registry.get(UnavailableToolWarning.class));
            own(resolver);
            return new BoundSessionToolResolver((agent, session) -> resolver.forCaller(ToolCallScope.ofSession(
                    session.userId(), session.id(), session.directories())));
        });
    }

    /** What holds for a tool where no rule decides: the permission plugin's setting. */
    void permissionMode(PermissionMode mode) {
        settingValues.put(PermissionPlugin.PERMISSION_MODE, mode);
    }

    /** Closes {@code resolver} with the runtime where it can be closed. */
    void own(Object resolver) {
        owned.add(() -> {
            if (resolver instanceof AutoCloseable closeable) closeable.close();
        });
    }

    /** The way the model was given, to be checked before the runtime is made. */
    ModelChoice modelChoice() {
        return new ModelChoice(configs, chatGateway, defaultModel, modelGateway);
    }

    /**
     * The model as the plugins that provide it, made the way it was given; the model bundle behind
     * configs is closed with the runtime. None where none was given and a plugin is to provide it.
     */
    List<Plugin> modelPlugin() {
        if (modelGateway != null) return SessionAdapterFactory.modelGateway(modelGateway);
        if (chatGateway != null) return SessionAdapterFactory.llmChat(chatGateway);
        if (configs.isEmpty()) return List.of();
        return SessionAdapterFactory.llmGateway(configs);
    }

    /** A record marked with {@code @SettingPrefix}, for {@code name} or unnamed ({@code null}). */
    record TypedSetting(String name, Object value) {
    }
}
