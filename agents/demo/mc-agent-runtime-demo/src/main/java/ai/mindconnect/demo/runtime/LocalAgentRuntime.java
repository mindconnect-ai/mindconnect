package ai.mindconnect.demo.runtime;

import java.util.List;

import ai.mindconnect.agent.capabilities.port.out.AgentResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.runtime.api.port.in.SessionService;
import ai.mindconnect.agent.runtime.api.port.in.TurnService;
import ai.mindconnect.agent.runtime.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.runtime.capabilities.subagent.SessionAgentResolver;
import ai.mindconnect.agent.runtime.llm.LlmCallTraceListener;
import ai.mindconnect.agent.runtime.llm.LlmGatewayModelPlugin;
import ai.mindconnect.agent.runtime.store.InMemorySessionStorePlugin;
import ai.mindconnect.agent.runtime.taskengine.service.EnginePlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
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
 * The agent runtime put together by hand on the plugin kernel, with as little as
 * it runs on: sessions in memory, turns on a local task queue, the model from the
 * LLM gateway, the given tools and agents, and instructions taken as they are.
 * Capabilities only as given — the SDK adds all of them.
 */
final class LocalAgentRuntime implements AutoCloseable {

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());

    /**
     * @param agents       the agents a session's agent may hand a task to by name
     * @param capabilities plugins of {@code mc-agent-runtime-capabilities} to install, such as sub-agents
     */
    LocalAgentRuntime(LlmChatService chat, SessionToolResolver tools, List<AgentDefinition> agents, List<Plugin> capabilities) {
        registry.install(plugin("host", into -> {
            into.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("demo")));
            into.provide(TaskQueue.class, () -> queue);
            into.provide(PromptRenderer.class, () -> (template, variables) -> template);
            into.contribute(SessionToolResolver.class, tools);
            into.contribute(SessionAgentResolver.class,
                    SessionAgentResolver.of(AgentResolver.of(agents.toArray(AgentDefinition[]::new))));
        }));
        registry.install(new JacksonPlugin(List.of()));
        registry.install(new InMemorySessionStorePlugin());
        registry.install(new LlmGatewayModelPlugin(chat, LlmCallTraceListener.NONE, name -> java.util.Optional.empty()));
        registry.install(new EnginePlugin(registry.supplier(TaskQueue.class), new InMemorySharedStateStore()));
        capabilities.forEach(registry::install);
        registry.start();
    }

    SessionService sessionService() {
        return registry.get(SessionService.class);
    }

    TurnService turns() {
        return registry.get(TurnService.class);
    }

    @Override
    public void close() {
        queue.close();
        registry.close();
    }

    private static Plugin plugin(String name, java.util.function.Consumer<PluginRegistry> install) {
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
