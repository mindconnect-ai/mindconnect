package ai.mindconnect.demo.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.StoredMessage;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.demo.session.OwnStorageDemo.UserStore;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** What {@link OwnStorageDemo} claims, with a model that always says the same: after a turn the program's store holds the session and its messages. */
class OwnStorageDemoTest {

    /** Answers every request with "Canberra." */
    static final class FixedModel implements ModelGateway {

        @Override
        public LlmAnswer ask(String requestId, String sessionId, LlmPrompt prompt, TurnEventListener events) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Canberra.")), Usage.ZERO);
        }

        @Override
        public void cancel(String requestId) {
        }
    }

    @Test
    void after_a_turn_the_programs_store_holds_the_session_and_its_messages() {
        UserStore store = new UserStore();
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(new FixedModel())
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(new Plugin() {
                    @Override
                    public String name() {
                        return "user-store";
                    }

                    @Override
                    public void install(PluginRegistry registry) {
                        registry.provide(SessionRepository.class, () -> store);
                        registry.provide(SessionMessageRepository.class, () -> store);
                    }
                })
                .build()) {
            Session session = runtime.openSession(AgentDefinition.of("assistant", "Answers.", "You answer."));

            assertThat(runtime.ask(session, "What is the capital of Australia?")).isEqualTo("Canberra.");

            assertThat(store.sessions).containsKey(session.id());
            assertThat(store.messages.get(session.id())).extracting(StoredMessage::message)
                    .extracting(TurnMessage::type, TurnMessage::text)
                    .contains(tuple(TurnMessage.Type.USER, "What is the capital of Australia?"),
                            tuple(TurnMessage.Type.ASSISTANT, "Canberra."));
        }
    }
}
