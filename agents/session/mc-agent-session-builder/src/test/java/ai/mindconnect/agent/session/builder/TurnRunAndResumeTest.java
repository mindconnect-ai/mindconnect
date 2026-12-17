package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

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
import ai.mindconnect.agent.loop.domain.TurnNotCompletedException;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;

/**
 * Waiting for a turn: run and resume come back once the turn stands still, however it stopped, and
 * ask gives the answer or throws; the listener of submit hears the turn to its end.
 */
@Timeout(20)
class TurnRunAndResumeTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.")
            .withToolBindings(List.of(ToolBinding.of("bash")))
            .withMaxRounds(5);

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
    void a_turn_in_a_session_that_is_not_there_is_refused_where_it_is_submitted() {
        try (SessionRuntime runtime = runtime()) {
            assertThatThrownBy(() -> runtime.turnService().submit(TurnRequest.text(SessionId.of("gone"), "Hi"), TurnListener.NOBODY))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("gone");
        }
    }

    @Test
    void a_turn_that_ends_after_the_wait_began_comes_back_completed() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Hi"));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("Hello.");
        }
    }

    @Test
    void a_turn_that_ended_before_the_wait_began_comes_back_at_once() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));
            Turn ended = runtime.turnService().run(TurnRequest.text(session.id(), "Hi"));

            // Nothing answered, nothing set going: the turn has long stood still when the wait begins.
            Turn again = runtime.turnService().resume(ended.id(), List.of());

            assertThat(again.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(again.id()).isEqualTo(ended.id());
        }
    }

    @Test
    void a_turn_that_parks_on_a_question_comes_back_waiting_for_the_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Run it"));

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(turn.interruptions()).hasSize(1);
        }
    }

    @Test
    void a_resumed_turn_that_ends_comes_back_completed() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Run it"));

            // Its end is told by a done event, which names the turn: only that wakes the wait.
            Turn ended = runtime.turnService().resume(waiting.id(), List.of(InterruptionAnswer.approve("c1")));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Ran it.");
        }
    }

    @Test
    void a_resumed_turn_that_asks_again_comes_back_waiting_for_the_new_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Run it twice"));

            Turn again = runtime.turnService().resume(waiting.id(), List.of(InterruptionAnswer.approve("c1")));

            assertThat(again.waitsForAnswer()).isTrue();
            assertThat(again.interruptions()).singleElement()
                    .satisfies(interruption -> assertThat(interruption.call().callId()).isEqualTo("c2"));
        }
    }

    @Test
    void a_turn_resumed_with_an_answer_that_is_not_delivered_comes_back_still_waiting() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Run it"));

            // Words answer no approval: the answer is not delivered, and nothing says so but the turn.
            Turn again = runtime.turnService().resume(waiting.id(), List.of(InterruptionAnswer.text("c1", "Go ahead.")));

            assertThat(again.waitsForAnswer()).isTrue();
            assertThat(again.interruptions()).isEqualTo(waiting.interruptions());
        }
    }

    @Test
    void resuming_a_turn_with_an_answer_to_a_call_it_never_had_is_refused() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.turnService().run(TurnRequest.text(session.id(), "Run it"));

            assertThatThrownBy(() -> runtime.turnService().resume(waiting.id(), List.of(InterruptionAnswer.approve("c9"))))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("c9");
        }
    }

    @Test
    void ask_throws_a_turn_that_stops_to_ask_with_what_it_asks() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            assertThatThrownBy(() -> runtime.turnService().ask(session.id(), "Run it"))
                    .isInstanceOf(TurnNotCompletedException.class);
            assertThat(runtime.turnService().getOpenInterruptions(session.id())).hasSize(1);
        }
    }

    @Test
    void ask_with_an_answerer_answers_every_stop_and_returns_the_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it twice."));
        List<String> asked = new CopyOnWriteArrayList<>();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            String answer = runtime.turnService().ask(session.id(), "Run it twice", interruption -> {
                asked.add(interruption.toolApproval().orElseThrow().toolName() + " " + interruption.id());
                return InterruptionAnswer.approve(interruption.id());
            });

            assertThat(answer).isEqualTo("Ran it twice.");
            assertThat(asked).containsExactly("bash c1", "bash c2");
        }
    }

    @Test
    void ask_with_an_answerer_whose_answer_the_turn_does_not_take_throws_instead_of_asking_forever() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            // Words answer no approval: the turn still asks the same.
            assertThatThrownBy(() -> runtime.turnService().ask(session.id(), "Run it",
                    interruption -> InterruptionAnswer.text(interruption.id(), "Go ahead.")))
                    .isInstanceOf(TurnNotCompletedException.class);
        }
    }

    @Test
    void ask_returns_the_answer() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            assertThat(runtime.turnService().ask(session.id(), "Hi")).isEqualTo("Hello.");
        }
    }

    @Test
    void the_listener_of_submit_hears_the_turn_through_its_wait_for_an_answer_to_its_end() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        Heard heard = new Heard();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            TurnId turnId = runtime.turnService().submit(TurnRequest.text(session.id(), "Run it"), heard);

            Turn waiting = heard.waits.poll(10, TimeUnit.SECONDS);
            assertThat(waiting.id()).isEqualTo(turnId);
            assertThat(waiting.interruptions()).singleElement()
                    .satisfies(interruption -> assertThat(interruption.call().callId()).isEqualTo("c1"));
            // Every event up to the stop was handed over before the stop was told.
            assertThat(heard.kindsAtStop.getFirst()).contains("asking_llm", "approval_requested").last().isEqualTo("waiting");

            runtime.turnService().submitResume(turnId, List.of(InterruptionAnswer.approve("c1")));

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
    void a_session_handle_streams_a_turn_and_answers_its_wait_without_naming_the_session() throws Exception {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        Heard heard = new Heard();

        try (SessionRuntime runtime = runtime();
             SessionHandle handle = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            TurnId turnId = handle.submit(SessionTurnRequest.text("Run it"), heard).turnId();

            assertThat(heard.waits.poll(10, TimeUnit.SECONDS).id()).isEqualTo(turnId);
            assertThat(handle.submitResume(List.of(InterruptionAnswer.approve("c1"))).turns()).contains(turnId);

            Turn ended = heard.ends.poll(10, TimeUnit.SECONDS);
            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.text()).isEqualTo("Ran it.");
            assertThat(runtime.turnService().findTurn(turnId).orElseThrow().sessionId()).isEqualTo(handle.sessionId());
        }
    }

    @Test
    void a_session_handle_runs_a_turn_reads_what_was_said_and_waits_until_idle() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime();
             SessionHandle handle = runtime.openSession(SessionSpec.of(ASSISTANT))) {
            assertThat(handle.cancel()).isEmpty();

            Turn turn = handle.run(SessionTurnRequest.text("Hi"));

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.text()).isEqualTo("Hello.");
            assertThat(handle.awaitIdle()).isEqualTo(ai.mindconnect.agent.session.domain.SessionStatus.IDLE);
            assertThat(handle.getMessages()).extracting(TurnMessage::text).containsExactly("Hi", "Hello.");
        }
    }

    @Test
    void the_listener_of_submit_is_told_once_that_a_failed_turn_ended() throws Exception {
        script.add(new IllegalStateException("the model is down"));
        Heard heard = new Heard();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            TurnId turnId = runtime.turnService().submit(TurnRequest.text(session.id(), "Hi"), heard);

            Turn ended = heard.ends.poll(10, TimeUnit.SECONDS);
            assertThat(ended.id()).isEqualTo(turnId);
            assertThat(ended.status()).isEqualTo(TurnStatus.FAILED);
            assertThat(runtime.turnService().findTurn(turnId).orElseThrow().status()).isEqualTo(TurnStatus.FAILED);
            assertThat(heard.ends).isEmpty();
            assertThat(heard.waits).isEmpty();
        }
    }

    @Test
    void a_listener_a_session_is_opened_with_hears_its_first_turn_from_the_beginning() {
        script.add(TurnMessage.assistant("Hello."));
        List<String> kinds = new CopyOnWriteArrayList<>();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));
            runtime.sessionService().listen(session.id(), SessionRecording.ofEvents(event -> kinds.add(event.kind())));

            runtime.turnService().ask(session.id(), "Hi");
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
        public void onEvent(TurnEvent event) {
            kinds.add(event.kind());
        }

        @Override
        public void onWaiting(Turn turn) {
            kindsAtStop.add(List.copyOf(kinds));
            waits.add(turn);
        }

        @Override
        public void onEnded(Turn turn) {
            kindsAtStop.add(List.copyOf(kinds));
            ends.add(turn);
        }
    }

    @Test
    void ask_throws_a_failed_turn_with_what_went_wrong() {
        script.add(new TurnFailedException(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)"),
                null));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            assertThatThrownBy(() -> runtime.turnService().ask(session.id(), "Hi"))
                    .isInstanceOfSatisfying(TurnFailedException.class, failed -> assertThat(failed.failure())
                            .isEqualTo(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)")));
        }
    }

    @Test
    void a_turn_that_fails_comes_back_failed() {
        script.add(new IllegalStateException("the model is down"));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.turnService().run(TurnRequest.text(session.id(), "Hi"));

            assertThat(turn.status()).isEqualTo(TurnStatus.FAILED);
        }
    }
}
