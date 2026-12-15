package ai.mindconnect.agent.session.builder;

import java.util.ArrayList;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.plugin.setting.Setting;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.setting.DefaultModel;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;
import ai.mindconnect.plugin.setting.SharedSetting;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * Makes the runtime from what the program said: installs the plugins in a registry — the host's
 * own or a new one — adds what the program handed over and hands out the runtime, not started yet,
 * which stops a queue it runs itself and closes what was made for it.
 */
final class SessionRuntimeFactory {

    private SessionRuntimeFactory() {
    }

    static PluginSessionRuntime create(SessionPart part) {
        part.modelChoice().check();
        List<Plugin> model = part.modelPlugin();
        // Made only when no plugin brings a queue, and then the runtime's to close.
        AtomicReference<LocalTaskQueue> local = new AtomicReference<>();
        PluginRegistry registry = registryWithSettings(part);
        Supplier<TaskQueue> queue = () -> local.updateAndGet(made -> made != null ? made
                : TaskQueuePlugin.localQueue(new InMemoryTaskStore(), registry));
        // What the host handed over itself wins over what the runtime and the class path bring.
        SessionPluginList.of(part, model, queue).forEach(plugin -> {
            if (part.plugins.contains(plugin) && !part.runtimePlugins.contains(plugin)) {
                registry.install(plugin);
            } else {
                registry.installBuiltIn(plugin);
            }
        });

        // The default model — defaultModel's, else the first of model(LlmConfig...): the config a new agent is
        // given when its creator names none, and what work without an agent of its own runs on, named in its
        // settings, so whoever reads them (the trace, the cost) sees the model it ran on.
        String defaultModel = part.modelChoice().defaultConfig();
        if (defaultModel != null) {
            // The weakest layer: an agent's own settings, the session's and every resolver's lie over it.
            registry.contribute(ModelSettingsResolver.class, session -> List.of(ModelSettings.of(defaultModel)),
                    Ordered.LAST);
            registry.provide(DefaultModel.class, () -> new DefaultModel(defaultModel));
        }
        List<PermissionRule> given = List.copyOf(part.permissionRules);
        registry.contribute(PermissionRuleSource.class, session -> given);
        part.toolResolvers.forEach(resolver ->
                registry.contribute(SessionToolResolver.class, new BoundSessionToolResolver(resolver)));
        // The built-in tools read their settings as they are made: once every plugin is installed and
        // before the start, which checks every setting read so far.
        part.builtInTools.forEach(tools -> registry.contribute(SessionToolResolver.class, tools.apply(registry)));
        part.skillResolvers.forEach(resolver ->
                registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(resolver)));
        part.agentResolvers.forEach(resolver ->
                registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(resolver)));
        if (!part.promptVariables.isEmpty()) {
            Map<String, Supplier<?>> variables = new LinkedHashMap<>(part.promptVariables);
            registry.contribute(PromptVariableProvider.class, (agent, session) -> {
                // Asked whenever the instructions are rendered; a value may be null.
                Map<String, Object> values = new LinkedHashMap<>();
                variables.forEach((name, value) -> values.put(name, value.get()));
                return values;
            });
        }
        if (!part.configs.isEmpty()) {
            SessionAdapterFactory.requireLlmModel(registry);
        }
        // The one service nothing here brings by default: say how to bring it.
        if (model.isEmpty() && !registry.provides(ModelGateway.class)) {
            throw new IllegalStateException("A runtime needs a model: call model(LlmConfig...), "
                    + "chatGateway(LlmChatGateway) or modelGateway(ModelGateway), or add a plugin that provides "
                    + "one before build()");
        }
        // A queue the host brought is the host's to close; what was handed over or made here is the runtime's.
        // Closed last first: the queue's workers stop before the resolvers they call are closed.
        List<AutoCloseable> owned = new ArrayList<>(part.owned);
        owned.add(() -> {
            if (local.get() != null) local.get().close();
        });
        CloseableGroup closing = new CloseableGroup("the session runtime", owned);
        return new PluginSessionRuntime(registry, closing::close);
    }

    /**
     * The registry the runtime is installed in, once with every setting given: the setting source, then what
     * the program set in code, the data directory among them — before any plugin is installed, so one may read
     * its settings while it installs.
     */
    static PluginRegistry registryWithSettings(SessionPart part) {
        if (part.settled != null) {
            return part.settled;
        }
        PluginRegistry registry = part.registry;
        if (part.settingSource != null) {
            SettingSource source = part.settingSource;
            registry.provide(SettingSource.class, () -> source);
        }
        part.settingValues.forEach((setting, value) -> set(registry, setting, value));
        if (part.dataDirectory != null) {
            registry.set(SharedSetting.DATA_DIRECTORY, part.dataDirectory);
        }
        SettingService settingService = registry.get(SettingService.class);
        part.typedSettings.forEach(typed -> settingService.set(typed.name(), typed.value()));
        // Without a data directory nothing is kept on files: every store in memory unless the program said where.
        if (part.dataDirectory == null && !part.settingValues.containsKey(SharedSetting.DATA_DIRECTORY)
                && part.typedSettings.stream().noneMatch(typed -> typed.value() instanceof PersistenceSetting)) {
            settingService.set(PersistenceSetting.of(Persistence.MEMORY));
        }
        part.settled = registry;
        return registry;
    }

    @SuppressWarnings("unchecked")
    private static <T> void set(PluginRegistry registry, Setting<T> setting, Object value) {
        registry.set(setting, (T) value);
    }
}
