package ai.mindconnect.demo.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.service.SessionStoreContract;
import ai.mindconnect.demo.session.OwnStorageDemo.UserStore;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.plugin.Plugin;

/**
 * What {@link OwnStorageDemo} claims: its store keeps the contract every session store keeps, and
 * after a turn, with a model that always says the same, it holds the session and its messages.
 */
@Timeout(30)
class OwnStorageDemoTest extends SessionStoreContract {

    private UserStore contracted;

    @Override
    protected SessionStore store() {
        contracted = new UserStore();
        return new DefaultSessionStore(contracted, contracted);
    }

    @Override
    protected SessionRepository sessions() {
        return contracted;
    }

    @Test
    void after_a_turn_the_programs_store_holds_the_session_and_its_messages() {
        UserStore store = new UserStore();
        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("Canberra."))
                .without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("user-store", registry -> {
                    registry.provide(SessionRepository.class, () -> store);
                    registry.provide(SessionMessageRepository.class, () -> store);
                }))
                .build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(AgentDefinition.builder()
                    .name("assistant")
                    .description("Answers.")
                    .instructions("You answer.")
                    .model("any")
                    .build()));

            assertThat(runtime.turnService().ask(session.id(), "What is the capital of Australia?")).isEqualTo("Canberra.");

            assertThat(store.sessions).containsKey(session.id());
            assertThat(store.messages.get(session.id())).extracting(StoredMessage::message)
                    .extracting(TurnMessage::type, TurnMessage::text)
                    .contains(tuple(TurnMessage.Type.USER, "What is the capital of Australia?"),
                            tuple(TurnMessage.Type.ASSISTANT, "Canberra."));
        }
    }
}
