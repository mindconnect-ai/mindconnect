package ai.mindconnect.agent.sdk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.jackson.IdJsonPlugin;
import ai.mindconnect.agent.jackson.LlmJsonPlugin;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.runtime.api.port.out.ModelGateway;
import ai.mindconnect.agent.runtime.api.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.runtime.capabilities.guard.InputGuard;
import ai.mindconnect.agent.runtime.capabilities.guard.InputGuardPlugin;
import ai.mindconnect.agent.runtime.capabilities.guard.OutputGuard;
import ai.mindconnect.agent.runtime.capabilities.guard.OutputGuardPlugin;
import ai.mindconnect.agent.runtime.capabilities.memory.InMemorySummaryStore;
import ai.mindconnect.agent.runtime.capabilities.memory.MemoryPlugin;
import ai.mindconnect.agent.runtime.capabilities.permission.ApprovalMemory;
import ai.mindconnect.agent.runtime.capabilities.permission.InMemoryApprovalMemory;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionPlugin;
import ai.mindconnect.agent.runtime.capabilities.permission.PermissionRuleSource;
import ai.mindconnect.agent.runtime.capabilities.prompt.PromptPlugin;
import ai.mindconnect.agent.runtime.capabilities.skill.SessionSkillResolver;
import ai.mindconnect.agent.runtime.capabilities.skill.SkillPlugin;
import ai.mindconnect.agent.runtime.capabilities.subagent.SessionAgentResolver;
import ai.mindconnect.agent.runtime.capabilities.subagent.SubAgentPlugin;
import ai.mindconnect.agent.runtime.capabilities.title.SessionTitlePlugin;
import ai.mindconnect.agent.runtime.capabilities.toolsearch.InMemoryToolActivation;
import ai.mindconnect.agent.runtime.capabilities.toolsearch.ToolSearchPlugin;
import ai.mindconnect.agent.runtime.capabilities.trace.LoggingTraceSink;
import ai.mindconnect.agent.runtime.capabilities.trace.TracePlugin;
import ai.mindconnect.agent.runtime.llm.LlmCallTraceListener;
import ai.mindconnect.agent.runtime.llm.LlmGatewayModelPlugin;
import ai.mindconnect.agent.runtime.store.InMemorySessionStorePlugin;
import ai.mindconnect.agent.runtime.taskengine.service.EnginePlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.sdk.inmemory.InMemoryAgentResolver;
import ai.mindconnect.agent.sdk.inmemory.InMemoryGuardResolver;
import ai.mindconnect.agent.sdk.inmemory.InMemorySkillResolver;
import ai.mindconnect.agent.sdk.inmemory.InMemorySourcePlugin;
import ai.mindconnect.agent.sdk.inmemory.InMemoryToolResolver;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.llm.runtime.api.port.in.LlmChatService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * Puts a runtime together. Without a word it is complete but for the model:
 * sessions kept in memory, every default capability on, tools allowed
 * unless a rule says otherwise. Everything a caller says here either hands
 * something over — an agent, a tool, a rule — or swaps a part.
 */
public final class AgentRuntimeBuilder {

    private final List<AgentDefinition> agents = new ArrayList<>();
    private final List<Tool> tools = new ArrayList<>();
    private final List<SessionToolResolver> toolResolver = new ArrayList<>();
    private final List<SkillDefinition> skills = new ArrayList<>();
    private final List<SkillResolver> skillResolver = new ArrayList<>();
    private final List<AgentResolver> agentResolver = new ArrayList<>();
    /** What was handed over and may be closed: the runtime closes it with itself. */
    private final List<Object> closedWithRuntime = new ArrayList<>();
    private final List<InputGuard> inputGuards = new ArrayList<>();
    private final List<OutputGuard> outputGuards = new ArrayList<>();
    private final List<PermissionRule> rules = new ArrayList<>();
    private final List<Plugin> more = new ArrayList<>();
    private final Set<Class<? extends Plugin>> left = new HashSet<>();
    private Plugin model;
    private String defaultModel;
    private PromptRenderer promptRenderer = (template, variables) -> template;
    private Plugin sessionStore = new InMemorySessionStorePlugin();
    private PermissionEffect unruledTools = PermissionEffect.ALLOW;
    private ScopeSupplier scope = ScopeSupplier.fixed(new Namespace("default"));
    private ApprovalMemory approvals;
    private Function<PluginRegistry, TaskQueue> taskQueue;

    AgentRuntimeBuilder() {
    }

    /**
     * The model, through the LLM gateway, with the config an agent runs on when
     * its model settings name none — the model stated once, for every agent.
     */
    public AgentRuntimeBuilder model(LlmChatService chat, String defaultModel) {
        this.defaultModel = defaultModel;
        return model(chat);
    }

    /** The model, through the LLM gateway. */
    public AgentRuntimeBuilder model(LlmChatService chat) {
        this.model = new LlmGatewayModelPlugin(chat, LlmCallTraceListener.NONE, model -> java.util.Optional.empty());
        return this;
    }

    /** The model, behind the runtime's own port: a test's script, a gateway of one's own. */
    public AgentRuntimeBuilder model(ModelGateway gateway) {
        this.model = provides("model", registry -> registry.provide(ModelGateway.class, () -> gateway));
        return this;
    }

    public AgentRuntimeBuilder agent(AgentDefinition agent) {
        agents.add(agent);
        return this;
    }

    public AgentRuntimeBuilder tool(Tool tool) {
        tools.add(tool);
        return this;
    }

    /**
     * Where tools come from besides the ones given one by one, such as our tool
     * plugins through {@code AgentRuntimePluginToolResolver}. The runtime asks
     * each for the tools an agent may use, and closes each that can be closed
     * when it is closed.
     */
    public AgentRuntimeBuilder toolResolver(SessionToolResolver... resolvers) {
        toolResolver.addAll(List.of(resolvers));
        closedWithRuntime.addAll(List.of(resolvers));
        return this;
    }

    /**
     * Tools that are the same in every session: the very resolver a bare loop
     * is given, such as our tool plugins through {@code AgentLoopPluginToolResolver}.
     * An agent is offered the ones its definition names; which calls ask first
     * is said with {@link #permissionRule}.
     */
    public AgentRuntimeBuilder toolResolver(ToolResolver resolver) {
        toolResolver.add(SessionToolResolver.of(resolver));
        closedWithRuntime.add(resolver);
        return this;
    }

    /** Skills from somewhere other than code — a directory of {@code SKILL.md} files, say — as a bare loop reads them. */
    public AgentRuntimeBuilder skillResolver(SkillResolver resolver) {
        skillResolver.add(resolver);
        return this;
    }

    /** Agents from somewhere other than code — a directory of agent files, say — as a bare loop reads them. */
    public AgentRuntimeBuilder agentResolver(AgentResolver resolver) {
        agentResolver.add(resolver);
        return this;
    }

    public AgentRuntimeBuilder skill(SkillDefinition skill) {
        skills.add(skill);
        return this;
    }

    public AgentRuntimeBuilder inputGuard(InputGuard guard) {
        inputGuards.add(guard);
        return this;
    }

    public AgentRuntimeBuilder outputGuard(OutputGuard guard) {
        outputGuards.add(guard);
        return this;
    }

    /** Whether a tool runs, waits for a person or is not there; the first rule that covers a tool decides. */
    public AgentRuntimeBuilder permissionRule(PermissionRule... rule) {
        rules.addAll(List.of(rule));
        return this;
    }

    /**
     * How an agent's instructions, written as a template, become what the model
     * reads — {@code new PebblePromptRenderer()} of {@code mc-agent-runtime-pebble},
     * say. Without one the instructions are read as they are written.
     */
    public AgentRuntimeBuilder promptRenderer(PromptRenderer renderer) {
        this.promptRenderer = renderer;
        return this;
    }

    /** What holds for a tool no rule covers. Allowed unless said otherwise: the program chose its tools itself. */
    public AgentRuntimeBuilder unruledTools(PermissionEffect effect) {
        this.unruledTools = effect;
        return this;
    }

    /**
     * Who says which namespace the running code works in, and for a host
     * that knows its users, who acts: a turn runs in the namespace and as
     * the user of the call that submitted it. One fixed namespace and
     * nobody acting unless said otherwise: a program that embeds the
     * runtime for itself has no tenants.
     */
    public AgentRuntimeBuilder scope(ScopeSupplier scope) {
        this.scope = scope;
        return this;
    }

    /**
     * The queue turns and tool calls run on, for a host that brings its own
     * — one that keeps its tasks in a database, one it also watches. It is
     * the host's to close. Without it the runtime runs a queue in memory and
     * closes it with itself.
     */
    public AgentRuntimeBuilder taskQueue(TaskQueue queue) {
        this.taskQueue = registry -> queue;
        return this;
    }

    /**
     * The host's queue, made from the runtime's services when it is first
     * asked for — after every plugin is installed — for a queue whose store
     * needs one of them, such as the mapper of a store that keeps its tasks
     * as JSON. It is the host's to close, like a queue it brought.
     */
    public AgentRuntimeBuilder taskQueue(Function<PluginRegistry, TaskQueue> queue) {
        this.taskQueue = queue;
        return this;
    }

    /** Where "allow for good" is kept, in place of the memory of this process. */
    public AgentRuntimeBuilder approvalMemory(ApprovalMemory approvals) {
        this.approvals = approvals;
        return this;
    }

    /** Where sessions are kept, in place of the memory of this process. */
    public AgentRuntimeBuilder sessionStore(Plugin providesSessionStore) {
        this.sessionStore = providesSessionStore;
        return this;
    }

    /** One more plugin: another source of agents, a capability of one's own. */
    public AgentRuntimeBuilder plugin(Plugin plugin) {
        more.add(plugin);
        return this;
    }

    /** Leaves a default capability out, e.g. {@code SessionTitlePlugin.class} to save its model call. */
    public AgentRuntimeBuilder without(Class<? extends Plugin> capability) {
        left.add(capability);
        return this;
    }

    public AgentRuntime build() {
        LocalTaskQueue local = taskQueue != null ? null : new LocalTaskQueue(new InMemoryTaskStore());
        Function<PluginRegistry, TaskQueue> queue = taskQueue != null ? taskQueue : into -> local;
        PluginRegistry registry = new DefaultPluginRegistry();
        ScopeSupplier scope = this.scope;
        List<Plugin> plugins = new ArrayList<>(List.of(
                provides("host", into -> {
                    into.provide(ScopeSupplier.class, () -> scope);
                    into.provide(TaskQueue.class, () -> queue.apply(into));
                }),
                // The mappers, made when first asked for: after every plugin has contributed its modules.
                new JacksonPlugin(List.of()),
                new IdJsonPlugin(),
                new LlmJsonPlugin(),
                sessionStore));
        if (model != null) {
            plugins.add(model);
        }
        plugins.addAll(List.of(
                new EnginePlugin(registry.supplier(TaskQueue.class), new InMemorySharedStateStore()),
                new InMemorySourcePlugin(
                        new InMemoryAgentResolver(agents),
                        new InMemorySkillResolver(skills),
                        new InMemoryToolResolver(tools),
                        new InMemoryGuardResolver(inputGuards, outputGuards)),
                provides("prompt-renderer", into -> into.provide(PromptRenderer.class, () -> promptRenderer)),
                // The JVM's zone for everyone: an embedding without users of its own.
                new PromptPlugin(java.time.Clock.systemUTC(), user -> java.time.ZoneId.systemDefault()),
                new SkillPlugin(),
                new ToolSearchPlugin(new InMemoryToolActivation(scope)),
                // Everything: an embedding keeps nothing of one session alone in its metadata.
                new SubAgentPlugin(key -> true, SubAgentPlugin.DEFAULT_MAX_DEPTH),
                new PermissionPlugin(unruledTools,
                        approvals != null ? approvals : new InMemoryApprovalMemory(scope)),
                new MemoryPlugin(new InMemorySummaryStore(scope)),
                new TracePlugin(new LoggingTraceSink()),
                new InputGuardPlugin(),
                new OutputGuardPlugin(),
                new ai.mindconnect.agent.runtime.capabilities.review.ResponseReviewPlugin(),
                new SessionTitlePlugin()));
        // A plugin of a kind the builder installs itself takes that one's place, so what the
        // capabilities add to a prompt keeps its order; every other one comes after them.
        List<Plugin> replacing = more.stream()
                // Only a kind with a name of its own: the builder's nameless ones are each something else.
                .filter(given -> !given.getClass().isAnonymousClass()
                        && plugins.stream().anyMatch(own -> own.getClass() == given.getClass())).toList();
        plugins.replaceAll(own -> replacing.stream()
                .filter(given -> given.getClass() == own.getClass()).findFirst().orElse(own));
        more.stream().filter(given -> !replacing.contains(given)).forEach(plugins::add);
        plugins.stream().filter(plugin -> !left.contains(plugin.getClass())).forEach(registry::install);

        if (defaultModel != null) {
            // The weakest layer: an agent's own settings and the session's lie over it.
            registry.contribute(ModelSettingsResolver.class, session -> List.of(ModelSettings.ofModel(defaultModel)));
        }
        List<PermissionRule> given = List.copyOf(rules);
        registry.contribute(PermissionRuleSource.class, session -> given);
        toolResolver.forEach(resolver -> registry.contribute(SessionToolResolver.class, resolver));
        skillResolver.forEach(resolver -> registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(resolver)));
        agentResolver.forEach(resolver -> registry.contribute(SessionAgentResolver.class, SessionAgentResolver.of(resolver)));
        List<Object> resolvers = List.copyOf(closedWithRuntime);
        try {
            registry.start();
        } catch (IllegalStateException e) {
            // The one service nothing here brings by default: say how to bring it.
            if (model == null && String.valueOf(e.getMessage()).contains(ModelGateway.class.getSimpleName())) {
                throw new IllegalStateException("A runtime needs a model: call model(...) or add a plugin "
                        + "that provides one before build()", e);
            }
            throw e;
        }
        // A queue the host brought is the host's to close; the resolvers it gave are the runtime's.
        return new AgentRuntime(registry, () -> {
            if (local != null) local.close();
            closeAll(resolvers);
        });
    }

    /** Closes every resolver that can be closed, each even when an earlier one failed; the first failure is thrown. */
    private static void closeAll(List<Object> resolvers) {
        RuntimeException failure = null;
        for (Object resolver : resolvers) {
            if (!(resolver instanceof AutoCloseable closeable)) continue;
            try {
                closeable.close();
            } catch (Exception e) {
                if (failure == null) failure = new IllegalStateException("Closing a tool resolver failed", e);
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }

    private static Plugin provides(String name, Consumer<PluginRegistry> install) {
        return new Plugin() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void install(PluginRegistry registry) {
                install.accept(registry);
            }
        };
    }
}
