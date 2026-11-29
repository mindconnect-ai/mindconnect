package ai.mindconnect.agent.protocol.runtime;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.adapter.InMemoryAgentRepository;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.plugin.title.SessionTitlePlugin;
import ai.mindconnect.agent.session.service.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.service.InMemorySessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/**
 * A runtime in memory with agents kept in the management, a model that says
 * what the test scripted, and the backend on it — what a test of the
 * protocol on the runtime needs and nothing else.
 */
final class BackendFixture implements AutoCloseable {

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    private final PluginRegistry pluginRegistry = new DefaultPluginRegistry();
    private final SessionRuntime runtime;

    BackendFixture(List<Tool> tools) {
        ScopeSupplier namespaces = ScopeSupplier.fixed(new Namespace("test"));
        SessionRepository sessions = new InMemorySessionRepository(namespaces);
        AgentRepository agents = new InMemoryAgentRepository(namespaces);
        pluginRegistry.provide(ScopeSupplier.class, () -> namespaces);
        var builder = new SessionRuntimeBuilder()
                .registry(pluginRegistry)
                .modelGateway(new ModelGateway() {
                    @Override
                    public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
                        synchronized (script) {
                            return LlmAnswer.of(List.of(script.pop()), new Usage(10, 1));
                        }
                    }

                    @Override
                    public void cancel(String requestId) {
                    }
                })
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "test-stores";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(SessionRepository.class, () -> sessions);
                        registry.provide(AgentRepository.class, () -> agents);
                        registry.provide(SessionMessageRepository.class,
                                () -> new InMemorySessionMessageRepository(namespaces, java.time.Clock.systemUTC()));
                    }
                })
                .plugin(new ManagementPlugin())
                .without(SessionTitlePlugin.class);
        tools.forEach(builder::tool);
        runtime = builder.build();
    }

    PluginRegistry registry() {
        return pluginRegistry;
    }

    /** What the model says next, in order. */
    void says(TurnMessage... answers) {
        synchronized (script) {
            script.addAll(List.of(answers));
        }
    }

    ManagedAgent agent(AgentDefinition definition) {
        return pluginRegistry.get(AgentManagement.class).create(ManagedAgent.of(definition));
    }

    AgentRuntimeBackend backend(Supplier<UserId> caller) {
        return AgentRuntimeBackend.on(pluginRegistry, caller);
    }

    @Override
    public void close() {
        runtime.close();
    }
}
