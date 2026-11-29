package ai.mindconnect.demo.agent.simple;

import java.io.IOException;
import ai.mindconnect.agent.plugin.toolregistry.ToolSettingSource;
import ai.mindconnect.llm.model.api.port.out.LlmModelBundle;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.management.api.domain.ManagedAgent;
import ai.mindconnect.agent.management.api.domain.SessionAgent;
import ai.mindconnect.agent.management.api.domain.SessionDirectories;
import ai.mindconnect.agent.management.api.port.in.SessionManagement;
import ai.mindconnect.agent.management.format.AgentJson;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.domain.TurnStatus;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.management.adapter.InMemoryAgentRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.InMemoryTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.InMemoryUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.InMemoryLlmCallTraceRepositoryPlugin;
import ai.mindconnect.agent.trace.plugin.LlmCallTracePlugin;
import ai.mindconnect.llm.adapter.memory.InMemoryLlmStorePlugin;
import ai.mindconnect.llm.gateway.LlmRepositoryPlugin;
import ai.mindconnect.agent.plugin.llm.LlmPlugin;
import ai.mindconnect.llm.model.standard.bundle.LlmStandardModelBundle;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.tools.todo.TodoPlugin;
import ai.mindconnect.agent.tools.usermemory.UserMemoryPlugin;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.jackson.JacksonPlugin;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.TurnService;

/**
 * What the demos share: a runtime in the process, made of the same plugins a
 * server installs — stores in memory, the LLM gateway on stored
 * configurations, the tools on the classpath, agents kept in the management
 * — and the few lines that ask an agent a question and wait for its answer.
 */
final class DemoRuntime {

    private DemoRuntime() {
    }

    /**
     * @param registry     where the runtime's plugins are installed, for the demo to ask for the management
     * @param toolSettings what a tool reads by key, e.g. {@code tavilyApiKey}
     */
    static SessionRuntime build(PluginRegistry registry, Map<String, String> toolSettings) {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(new Namespace("demo")));
        SessionRuntime runtime = new SessionRuntimeBuilder()
                .registry(registry)
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "scope";
                    }

                    @Override
                    public void install(PluginRegistry into) {
                        into.provide(ScopeSupplier.class, () -> scope);
                    }
                })
                // The runtime's mapper as the demos always had it.
                .plugin(new JacksonPlugin(List.of(mapper -> mapper.addModule(new JavaTimeModule())
                        .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES))))
                // Everything kept in memory, gone with the demo; the LLM configurations in the demo's namespace.
                .plugin(new LlmRepositoryPlugin())
                .plugin(new InMemoryLlmStorePlugin(() -> scope.namespace().value()))
                .plugin(new InMemoryAgentRepositoryPlugin())
                .plugin(new InMemoryLlmCallTraceRepositoryPlugin())
                .plugin(new InMemoryTodoListRepositoryPlugin())
                .plugin(new InMemoryUserMemoryRepositoryPlugin())
                // The model of the runtime: the stored LLM configuration an agent names.
                // The process environment for a ${VAR}, our standard models, and the tools' settings.
                .plugin(providing("demo-environment", into -> {
                    into.provide(EnvVarResolver.class, EnvVarResolver::system);
                    into.provide(LlmModelBundle.class, LlmStandardModelBundle::create);
                    into.provide(ToolSettingSource.class, () -> key -> Optional.ofNullable(toolSettings.get(key)));
                }))
                .plugin(new LlmPlugin())
                // Every model call of a turn into the trace repository the stores provide.
                .plugin(new LlmCallTracePlugin())
                .plugin(new ToolRegistryPlugin())
                .plugin(new ManagementPlugin())
                // The todo and memory tools on the classpath work on these two.
                .plugin(new TodoPlugin())
                .plugin(new UserMemoryPlugin())
                .build();
        // The tools bind their providers once the runtime's services are there.
        registry.get(ToolRegistryPlugin.class).warmUp();
        return runtime;
    }

    static void llmConfigFromClasspath(PluginRegistry registry, String resource) {
        try {
            registry.get(LlmConfigRepository.class).save(json(registry).readValue(read(resource), LlmConfig.class));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An agent file in the stored form or the one written before 1.0. */
    static void agentFromClasspath(PluginRegistry registry, String resource) {
        registry.get(AgentManagement.class).create(new AgentJson(json(registry)).read(read(resource)));
    }

    static void agent(PluginRegistry registry, AgentDefinition definition) {
        registry.get(AgentManagement.class).create(ManagedAgent.of(definition));
    }

    /**
     * Asks the stored agent of that name in a session of its own and waits
     * for the answer.
     *
     * @param events what happens in the session meanwhile, its sub-agents' sessions included
     */
    static String ask(PluginRegistry registry, String agentName, String user, String question,
                      Consumer<SessionEvent> events) {
        ManagedAgent agent = registry.get(AgentManagement.class).findByName(agentName)
                .orElseThrow(() -> new IllegalArgumentException("No agent named " + agentName));
        SessionId session = registry.get(SessionManagement.class).open(UserId.of(user), null,
                new SessionAgent.Ref(agent.id()), null, SessionDirectories.NONE).id();
        CompletableFuture<String> answer = new CompletableFuture<>();
        // The session's one stream tells all of it: what the turn and its sub-agents do, and how the turn ends.
        Subscription following = registry.get(SessionService.class).stream(session, true, event -> {
            events.accept(event);
            if (!event.sessionId().equals(session) || event.ofSubAgent()) {
                return;
            }
            switch (event.typed()) {
                case SessionStreamEvent.Done done when done.status() == TurnStatus.COMPLETED -> answer.complete(done.text());
                case SessionStreamEvent.Done done ->
                        answer.completeExceptionally(new IllegalStateException("The turn ended " + done.status()));
                case SessionStreamEvent.Error error -> answer.completeExceptionally(new IllegalStateException(error.message()));
                default -> { }
            }
        });
        registry.get(TurnService.class).submit(TurnRequest.text(session, question));
        try {
            return answer.join();
        } catch (java.util.concurrent.CompletionException e) {
            throw e.getCause() instanceof RuntimeException failure ? failure : e;
        } finally {
            following.close();
        }
    }

    private static ObjectMapper json(PluginRegistry registry) {
        return registry.get(JsonMapperFactory.class).create().registerModule(new JavaTimeModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    }

    private static String read(String resource) {
        try (InputStream in = DemoRuntime.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalArgumentException("Classpath resource not found: " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A plugin without a class of its own: a name and what it installs. */
    private static Plugin providing(String name, Consumer<PluginRegistry> install) {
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
