package ai.mindconnect.demo.runtime;

import java.util.List;

import ai.mindconnect.agent.runtime.api.port.in.SessionService;
import ai.mindconnect.agent.runtime.api.port.in.TurnService;
import ai.mindconnect.agent.runtime.api.port.out.PromptRenderer;
import ai.mindconnect.agent.runtime.api.port.out.Tool;
import ai.mindconnect.agent.runtime.api.port.out.ToolResolver;
import ai.mindconnect.agent.runtime.engine.service.EnginePlugin;
import ai.mindconnect.agent.runtime.llm.LlmCallTraceListener;
import ai.mindconnect.agent.runtime.llm.LlmGatewayModelPlugin;
import ai.mindconnect.agent.runtime.store.InMemorySessionStorePlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.llm.runtime.api.port.in.LlmChat;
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
 * LLM gateway, the given tools, and instructions taken as they are. No capability
 * on top — that is what the SDK adds.
 */
final class LocalAgentRuntime implements AutoCloseable {

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());

    LocalAgentRuntime(LlmChat chat, List<Tool> tools) {
        registry.install(plugin("host", into -> {
            into.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("demo")));
            into.provide(TaskQueue.class, () -> queue);
            into.provide(PromptRenderer.class, () -> (template, variables) -> template);
            into.contribute(ToolResolver.class, ToolResolver.of(tools));
        }));
        registry.install(new JacksonPlugin(List.of()));
        registry.install(new InMemorySessionStorePlugin());
        registry.install(new LlmGatewayModelPlugin(chat, LlmCallTraceListener.NONE, name -> java.util.Optional.empty()));
        registry.install(new EnginePlugin(registry.supplier(TaskQueue.class), new InMemorySharedStateStore()));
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
