package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnFailedException;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Waiting for a turn: run and answer come back once the turn stands still, however it stopped; the
 * listener of submit hears the turn to its end.
 */
@Timeout(20)
class PluginSessionRuntimeTest {

    private static final AgentDefinition ASSISTANT = new AgentDefinition("assistant", "Helps.", "You help.",
            ModelSettings.ofModel("any"), List.of(ToolBinding.of("bash")), 5, Map.of());

    /** The model's next steps: an answer, or a failure to throw; each after a pause, so the wait begins first. */
    private final Deque<Object> script = new ArrayDeque<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request,
                                          TurnEventListener events, BooleanSupplier cancelRequested) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            Object next = script.pop();
            if (next instanceof RuntimeException failure) {
                throw failure;
            }
            return LlmAnswer.of(List.of((TurnMessage) next), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    private SessionRuntime runtime() {
        return new SessionRuntimeBuilder().modelGateway(model)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.",
                        Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .without(SessionTitleGeneratorPlugin.class).build();
    }

    @Test
    void a_turn_submitted_with_nobody_to_hear_it_takes_no_place_for_a_listener() {
        AtomicReference<TurnListener> handedOn = new AtomicReference<>();
        PluginRegistry registry = new DefaultPluginRegistry();
        // The turn service as far as submit goes: it keeps the listener it is handed.
        registry.provide(TurnService.class, () -> (TurnService) Proxy.newProxyInstance(
                TurnService.class.getClassLoader(), new Class<?>[] {TurnService.class}, (service, method, arguments) -> {
                    handedOn.set((TurnListener) arguments[1]);
                    return TurnId.of("t1");
                }));
        SessionRuntime runtime = new PluginSessionRuntime(registry, () -> { });

        runtime.submit(TurnRequest.text(SessionId.of("s1"), "Hi"), TurnListener.NOBODY);

        // Nobody, as it is: wrapped, the turn service would take it for a listener and keep its place.
        assertThat(handedOn.get()).isSameAs(TurnListener.NOBODY);
    }

    @Test
    void a_turn_in_a_session_that_is_not_there_is_refused_where_it_is_submitted() {
        try (SessionRuntime runtime = runtime()) {
            assertThatThrownBy(() -> runtime.submit(TurnRequest.text(SessionId.of("gone"), "Hi"), TurnListener.NOBODY))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("gone");
        }
    }

    @Test
    void a_turn_that_ends_after_the_wait_began_comes_back_completed() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.run(TurnRequest.text(session.id(), "Hi"));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("Hello.");
        }
    }

    @Test
    void a_turn_that_ended_before_the_wait_began_comes_back_at_once() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));
            Turn ended = runtime.run(TurnRequest.text(session.id(), "Hi"));

            // Nothing answered, nothing set going: the turn has long stood still when the wait begins.
            Turn again = runtime.resume(ended.id());

            assertThat(again.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(again.id()).isEqualTo(ended.id());
        }
    }

    @Test
    void a_turn_that_parks_on_a_question_comes_back_waiting_for_the_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.run(TurnRequest.text(session.id(), "Run it"));

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(turn.interruptions()).hasSize(1);
        }
    }

    @Test
    void a_resumed_turn_that_ends_comes_back_completed() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.run(TurnRequest.text(session.id(), "Run it"));

            // Its end is told by a done event, which names the turn: only that wakes the wait.
            Turn ended = runtime.resume(waiting.id(), InterruptionAnswer.approve("c1"));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Ran it.");
        }
    }

    @Test
    void a_resumed_turn_that_asks_again_comes_back_waiting_for_the_new_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.run(TurnRequest.text(session.id(), "Run it twice"));

            Turn again = runtime.resume(waiting.id(), InterruptionAnswer.approve("c1"));

            assertThat(again.waitsForAnswer()).isTrue();
            assertThat(again.interruptions()).singleElement()
                    .satisfies(interruption -> assertThat(interruption.call().callId()).isEqualTo("c2"));
        }
    }

    @Test
    void the_listener_of_submit_hears_the_turn_through_its_wait_for_an_answer_to_its_end() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        Heard heard = new Heard();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));

            TurnId turnId = runtime.submit(TurnRequest.text(session.id(), "Run it"), heard);

            Turn waiting = heard.waits.poll(10, TimeUnit.SECONDS);
            assertThat(waiting.id()).isEqualTo(turnId);
            assertThat(waiting.interruptions()).singleElement()
                    .satisfies(interruption -> assertThat(interruption.call().callId()).isEqualTo("c1"));
            // Every event up to the stop was handed over before the stop was told.
            assertThat(heard.kindsAtStop.getFirst()).contains("asking_llm", "approval_requested").last().isEqualTo("waiting");

            runtime.submitResume(turnId, InterruptionAnswer.approve("c1"));

            Turn ended = heard.ends.poll(10, TimeUnit.SECONDS);
            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.text()).isEqualTo("Ran it.");
            assertThat(heard.kindsAtStop.getLast()).contains("approval_resolved", "resumed", "tool_call_result")
                    .last().isEqualTo("done");
            assertThat(heard.waits).isEmpty();
            assertThat(heard.ends).isEmpty();
        }
    }

    @Test
    void the_listener_of_submit_is_told_once_that_a_failed_turn_ended() throws Exception {
        script.add(new IllegalStateException("the model is down"));
        Heard heard = new Heard();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));

            TurnId turnId = runtime.submit(TurnRequest.text(session.id(), "Hi"), heard);

            Turn ended = heard.ends.poll(10, TimeUnit.SECONDS);
            assertThat(ended.id()).isEqualTo(turnId);
            assertThat(ended.status()).isEqualTo(TurnStatus.FAILED);
            assertThat(runtime.getTurn(turnId).status()).isEqualTo(TurnStatus.FAILED);
            assertThat(heard.ends).isEmpty();
            assertThat(heard.waits).isEmpty();
        }
    }

    @Test
    void a_listener_a_session_is_opened_with_hears_its_first_turn_from_the_beginning() {
        script.add(TurnMessage.assistant("Hello."));
        List<String> kinds = new CopyOnWriteArrayList<>();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT),
                    SessionRecording.ofEvents(event -> kinds.add(event.kind())));

            runtime.ask(session.id(), "Hi");
        }

        assertThat(kinds).contains("asking_llm");
    }

    /** What a turn's listener is told, and the kinds of the events it had heard at each stop. */
    private static final class Heard implements TurnListener {

        private final List<String> kinds = new CopyOnWriteArrayList<>();
        private final List<List<String>> kindsAtStop = new CopyOnWriteArrayList<>();
        private final BlockingQueue<Turn> waits = new LinkedBlockingQueue<>();
        private final BlockingQueue<Turn> ends = new LinkedBlockingQueue<>();

        @Override
        public void event(TurnEvent event) {
            kinds.add(event.kind());
        }

        @Override
        public void waiting(Turn turn) {
            kindsAtStop.add(List.copyOf(kinds));
            waits.add(turn);
        }

        @Override
        public void ended(Turn turn) {
            kindsAtStop.add(List.copyOf(kinds));
            ends.add(turn);
        }
    }

    @Test
    void ask_throws_a_failed_turn_with_what_went_wrong() {
        script.add(new TurnFailedException(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)"),
                null));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));

            assertThatThrownBy(() -> runtime.ask(session.id(), "Hi"))
                    .isInstanceOfSatisfying(TurnFailedException.class, failed -> assertThat(failed.failure())
                            .isEqualTo(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)")));
        }
    }

    @Test
    void a_turn_that_fails_comes_back_failed() {
        script.add(new IllegalStateException("the model is down"));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.open(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.run(TurnRequest.text(session.id(), "Hi"));

            assertThat(turn.status()).isEqualTo(TurnStatus.FAILED);
        }
    }
}
