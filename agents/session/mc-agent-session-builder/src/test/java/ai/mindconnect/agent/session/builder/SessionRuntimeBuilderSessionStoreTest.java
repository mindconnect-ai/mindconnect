package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;

/** A store of the program's own, provided by a plugin made with {@code Plugin.of}, is the one the runtime keeps its sessions in. */
class SessionRuntimeBuilderSessionStoreTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.builder()
            .name("assistant")
            .description("Answers.")
            .instructions("You answer.")
            .model("any")
            .build();

    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Canberra.")), Usage.ZERO);
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @Test
    void the_store_a_plugin_provides_keeps_the_sessions_and_their_messages() {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.local());
        SessionRepository sessions = new InMemorySessionRepository(scope);
        SessionMessageRepository messages = new InMemorySessionMessageRepository(scope, Clock.systemUTC());
        DefaultPluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("own-store", into -> {
                    into.provide(SessionRepository.class, () -> sessions);
                    into.provide(SessionMessageRepository.class, () -> messages);
                }))
                .registry(registry)
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
            runtime.turnService().ask(session.id(), "What is the capital of Australia?");

            assertThat(registry.get(SessionRepository.class)).isSameAs(sessions);
            assertThat(registry.get(SessionMessageRepository.class)).isSameAs(messages);
            assertThat(sessions.find(session.id())).isPresent();
            assertThat(messages.findBySession(session.id())).extracting(StoredMessage::message)
                    .extracting(TurnMessage::text).contains("What is the capital of Australia?", "Canberra.");
        }
    }

    @Test
    void without_a_store_the_sessions_are_kept_in_memory() {
        DefaultPluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(model)
                .without(SessionTitleGeneratorPlugin.class)
                .registry(registry)
                .build()) {
            assertThat(registry.get(SessionRepository.class)).isInstanceOf(InMemorySessionRepository.class);
            assertThat(registry.get(SessionMessageRepository.class)).isInstanceOf(InMemorySessionMessageRepository.class);
        }
    }
}
