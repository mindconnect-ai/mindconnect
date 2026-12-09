package ai.mindconnect.agent.plugin.title;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.session.domain.ModelCall;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.port.out.BackgroundWorker;
import ai.mindconnect.agent.session.port.out.ModelSettingsResolver;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.PluginRegistry;

/** The title is asked of the model like every other call of the session: through its hooks. */
class SessionTitleGeneratorPluginTest {

    private static final AgentDefinition HELPER = AgentDefinition.builder()
            .name("helper")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .maxRounds(5)
            .build();

    private final List<LlmPrompt> asked = new ArrayList<>();
    private final List<SessionLifecycleEvent> told = new ArrayList<>();
    /** Whether the model's answer comes back cut off, as a cancel or the output limit leaves it. */
    private boolean cutOff;
    private Session stored = new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(), HELPER, Map.of(), Instant.EPOCH);

    @Test
    void a_model_call_hook_sees_the_title_call_and_what_it_changes_is_what_the_model_reads() {
        PluginRegistry registry = registry();
        List<ModelCall> seen = new ArrayList<>();
        registry.around(SessionHook.MODEL_CALL, (call, next) -> {
            seen.add(call);
            LlmAnswer answer = next.apply(call.with(call.prompt().withLastUserMessage(message ->
                    message.withText(message.text().replace("Ada Lovelace", "[NAME_1]")))));
            return answer.withMessages(answer.messages().stream()
                    .map(message -> message.withText(message.text().replace("[NAME_1]", "Ada Lovelace")))
                    .toList());
        });
        registry.start();

        registry.all(BackgroundWorker.class).getFirst().run(Map.of("sessionId", "s1"));

        assertThat(seen).singleElement().satisfies(call -> {
            assertThat(call.purpose()).isEqualTo("session-title");
            assertThat(call.context().session().id()).isEqualTo(SessionId.of("s1"));
            assertThat(call.context().turnId()).as("no turn asks for the title").isNull();
        });
        assertThat(asked).singleElement().satisfies(prompt ->
                assertThat(prompt.history().getLast().text()).contains("[NAME_1]").doesNotContain("Ada Lovelace"));
        assertThat(stored.metadata()).containsEntry(SessionTitleGeneratorPlugin.TITLE, "Greeting Ada Lovelace");
    }

    @Test
    void a_title_that_is_found_is_told_as_the_session_renamed_and_as_no_event_of_a_turn() {
        PluginRegistry registry = registry();
        registry.start();

        registry.all(BackgroundWorker.class).getFirst().run(Map.of("sessionId", "s1"));

        assertThat(told).containsExactly(new SessionLifecycleEvent.Renamed(SessionId.of("s1"), "Greeting [NAME_1]"));
    }

    @Test
    void a_title_is_asked_of_the_model_the_turn_ran_on_the_agents_own_over_the_default() {
        PluginRegistry registry = registry();
        // As the runtime contributes its default config: the weakest layer.
        registry.contribute(ModelSettingsResolver.class, session -> List.of(ModelSettings.ofModel("luna")),
                Ordered.LAST);
        registry.start();

        registry.all(BackgroundWorker.class).getFirst().run(Map.of("sessionId", "s1"));

        assertThat(asked).singleElement().satisfies(prompt ->
                assertThat(prompt.modelSettings().model()).isEqualTo("any"));
    }

    @Test
    void a_title_that_came_back_cut_off_is_not_stored() {
        PluginRegistry registry = registry();
        registry.start();
        cutOff = true;

        registry.all(BackgroundWorker.class).getFirst().run(Map.of("sessionId", "s1"));

        assertThat(stored.metadata()).doesNotContainKey(SessionTitleGeneratorPlugin.TITLE);
        assertThat(told).isEmpty();
    }

    private PluginRegistry registry() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ModelGateway.class, () -> new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                asked.add(prompt);
                return new LlmAnswer(List.of(TurnMessage.assistant("Greeting [NAME_1]")), Usage.of(1, 1), cutOff);
            }

            @Override
            public OptionalInt contextWindowTokens(ModelSettings settings) {
                return OptionalInt.empty();
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        });
        registry.provide(SessionEventPublisher.class, () -> new SessionEventPublisher() {
            @Override
            public void publish(TurnEvent event) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void publish(SessionLifecycleEvent event) {
                told.add(event);
            }
        });
        registry.provide(SessionStore.class, () -> new SessionStore() {
            @Override
            public Session create(Session session) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<Session> find(SessionId sessionId) {
                return Optional.of(stored);
            }

            @Override
            public Optional<Session> update(SessionId sessionId, UnaryOperator<Session> change) {
                stored = change.apply(stored);
                return Optional.of(stored);
            }

            @Override
            public List<StoredMessage> history(SessionId sessionId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<StoredMessage> history(SessionId sessionId, TurnId turnId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int deleteRange(SessionId sessionId, long from, long to) {
                throw new UnsupportedOperationException();
            }

            @Override
            public void deleteMessages(SessionId sessionId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public SessionSteering findSteering(SessionId sessionId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public SessionSteering updateSteering(SessionId sessionId, UnaryOperator<SessionSteering> change) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<TurnMessage> messages(SessionId sessionId) {
                return List.of(TurnMessage.user("Hello, I am Ada Lovelace."), TurnMessage.assistant("Hello Ada."));
            }

            @Override
            public List<TurnMessage> messages(SessionId sessionId, TurnId turnId) {
                return messages(sessionId).stream().filter(message -> turnId.equals(message.turnId())).toList();
            }

            @Override
            public List<TurnMessage> append(SessionId sessionId, List<TurnMessage> messages) {
                throw new UnsupportedOperationException();
            }

            @Override
            public TurnMessage updateMessageMetadata(SessionId sessionId, String messageId,
                                                     UnaryOperator<Map<String, Object>> change) {
                throw new UnsupportedOperationException();
            }
        });
        registry.install(new SessionTitleGeneratorPlugin());
        return registry;
    }
}
