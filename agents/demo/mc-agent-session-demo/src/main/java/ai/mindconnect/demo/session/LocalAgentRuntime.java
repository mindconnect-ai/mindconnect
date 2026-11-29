package ai.mindconnect.demo.session;

import java.util.List;
import java.util.function.Consumer;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.AgentResolver;
import ai.mindconnect.agent.loop.port.out.PromptRenderer;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.TurnService;
import ai.mindconnect.agent.session.api.port.out.SessionToolResolver;
import ai.mindconnect.agent.session.api.port.out.SessionAgentResolver;
import ai.mindconnect.agent.plugin.llm.LlmGatewayModelPlugin;
import ai.mindconnect.agent.session.service.SessionPlugin;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.llm.gateway.api.port.in.LlmChatGateway;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/**
 * The agent runtime put together by hand on the plugin kernel, with as little as
 * it runs on: sessions in memory, turns on a local task queue, the model from the
 * LLM gateway, the given tools and agents, and instructions taken as they are.
 * Capabilities only as given — SessionRuntimeBuilder adds all of them.
 */
final class LocalAgentRuntime implements AutoCloseable {

    private final PluginRegistry registry = new DefaultPluginRegistry();
    private final LocalTaskQueue queue = new LocalTaskQueue(new InMemoryTaskStore());

    /**
     * @param agents       the agents a session's agent may hand a task to by name
     * @param capabilities plugins of {@code mc-agent-plugins-standard} to install, such as sub-agents
     */
    LocalAgentRuntime(LlmChatGateway chat, SessionToolResolver tools, List<AgentDefinition> agents, List<Plugin> capabilities) {
        registry.install(plugin("host", into -> {
            into.provide(ScopeSupplier.class, () -> ScopeSupplier.fixed(new Namespace("demo")));
            into.provide(TaskQueue.class, () -> queue);
            into.provide(PromptRenderer.class, () -> (template, variables) -> template);
            into.contribute(SessionToolResolver.class, tools);
            into.contribute(SessionAgentResolver.class,
                    SessionAgentResolver.of(AgentResolver.of(agents.toArray(AgentDefinition[]::new))));
        }));
        registry.install(new JacksonPlugin(List.of()));
        registry.install(new SessionPlugin());
        registry.provide(LlmChatGateway.class, () -> chat);
        registry.install(new LlmGatewayModelPlugin());
        registry.install(new TaskQueuePlugin());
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

    private static Plugin plugin(String name, Consumer<PluginRegistry> install) {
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
