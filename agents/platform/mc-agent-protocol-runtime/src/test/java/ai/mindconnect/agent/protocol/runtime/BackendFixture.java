package ai.mindconnect.agent.protocol.runtime;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.out.AgentRepository;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SubAgentInheritance;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;

/**
 * A runtime in memory with agents kept in the management, a model that says
 * what the test scripted, and the backend on it — what a test of the
 * protocol on the runtime needs and nothing else.
 */
final class BackendFixture implements AutoCloseable {

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    /** Scripts of their own, for the agents whose instructions hold the key; the rest says {@link #script}. */
    private final Map<String, Deque<Supplier<TurnMessage>>> scripts = new ConcurrentHashMap<>();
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
                        Optional<Supplier<TurnMessage>> own;
                        synchronized (script) {
                            own = scripts.entrySet().stream()
                                    .filter(entry -> request.instructions().contains(entry.getKey()))
                                    .findFirst().map(entry -> entry.getValue().pop());
                            if (own.isEmpty()) {
                                return LlmAnswer.of(List.of(script.pop()), Usage.of(10, 1));
                            }
                        }
                        return LlmAnswer.of(List.of(own.get().get()), Usage.of(10, 1));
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
                        // As the management builder has it: a sub-agent does not follow its caller's stored agent.
                        registry.provide(SubAgentInheritance.class, () -> java.util.Set.of(Session.WORKING_DIRECTORY,
                                Session.ADDITIONAL_DIRECTORIES)::contains);
                        registry.provide(SessionMessageRepository.class,
                                () -> new InMemorySessionMessageRepository(namespaces, java.time.Clock.systemUTC()));
                    }
                })
                .plugin(new ManagementPlugin())
                .without(SessionTitleGeneratorPlugin.class);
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

    /** What the agent whose instructions hold {@code instructions} says next; it may wait first. */
    void says(String instructions, Supplier<TurnMessage> answer) {
        synchronized (script) {
            scripts.computeIfAbsent(instructions, key -> new ArrayDeque<>()).add(answer);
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
