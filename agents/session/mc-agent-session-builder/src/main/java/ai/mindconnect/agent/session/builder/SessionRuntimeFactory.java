package ai.mindconnect.agent.session.builder;

import java.util.ArrayList;
import ai.mindconnect.agent.session.port.out.PromptVariableProvider;
import ai.mindconnect.plugin.Setting;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicReference;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;

import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.port.out.PermissionRuleSource;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.port.out.SessionAgentResolver;
import ai.mindconnect.common.assembly.CloseableGroup;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * Makes the runtime from what the program said: installs the plugins in a registry — the host's
 * own or a new one — adds what the program handed over, starts the registry and hands out the
 * runtime, which stops a queue it runs itself and closes what was made for it.
 */
final class SessionRuntimeFactory {

    private SessionRuntimeFactory() {
    }

    static SessionRuntime create(SessionPart part) {
        part.modelChoice().check();
        List<Plugin> model = part.modelPlugin();
        // Made only when no plugin brings a queue, and then the runtime's to close.
        AtomicReference<LocalTaskQueue> local = new AtomicReference<>();
        PluginRegistry registry = part.registry != null ? part.registry : new DefaultPluginRegistry();
        Supplier<TaskQueue> queue = () -> local.updateAndGet(made -> made != null ? made
                : new LocalTaskQueue(new InMemoryTaskStore())
                        .withRetention(registry.setting(InstallationSetting.TASK_QUEUE_RETENTION))
                        .withMaintenanceInterval(registry.setting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL)));
        UserEventHub userEventHub = new UserEventHub(registry.supplier(SessionStore.class),
                registry.supplier(ScopeSupplier.class));
        registry.contribute(SessionEventListener.class, userEventHub);
        registry.contribute(SessionCleanup.class, userEventHub::forget);
        // Before any plugin is installed: one may read its settings while it installs.
        part.settingValues.forEach((setting, value) -> set(registry, setting, value));
        SessionPluginList.of(part, model, queue).forEach(registry::install);

        // The config an agent that names none runs on — defaultModel's, else the first of model(LlmConfig...) —
        // named in its settings, so whoever reads them (the trace, the cost) sees the model it ran on.
        String defaultModel = part.modelChoice().defaultConfig();
        if (defaultModel != null) {
            // The weakest layer: an agent's own settings, the session's and every resolver's lie over it.
            registry.contribute(ModelSettingsResolver.class, session -> List.of(ModelSettings.ofModel(defaultModel)),
                    Ordered.LAST);
        }
        List<PermissionRule> given = List.copyOf(part.permissionRules);
        registry.contribute(PermissionRuleSource.class, session -> given);
        part.toolResolvers.forEach(resolver -> registry.contribute(SessionToolResolver.class, resolver));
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
        // The one service nothing here brings by default: say how to bring it.
        if (model.isEmpty() && !registry.provides(ModelGateway.class)) {
            throw new IllegalStateException("A runtime needs a model: call model(LlmConfig...), "
                    + "chatGateway(LlmChatGateway) or modelGateway(ModelGateway), or add a plugin that provides "
                    + "one before build()");
        }
        registry.start();
        // A queue the host brought is the host's to close; what was handed over or made here is the runtime's.
        // Closed last first: the queue's workers stop before the resolvers they call are closed.
        List<AutoCloseable> owned = new ArrayList<>(part.owned);
        owned.add(() -> {
            if (local.get() != null) local.get().close();
        });
        CloseableGroup closing = new CloseableGroup("the session runtime", owned);
        return new PluginSessionRuntime(registry, closing::close, userEventHub);
    }

    @SuppressWarnings("unchecked")
    private static <T> void set(PluginRegistry registry, Setting<T> setting, Object value) {
        registry.set(setting, (T) value);
    }
}
