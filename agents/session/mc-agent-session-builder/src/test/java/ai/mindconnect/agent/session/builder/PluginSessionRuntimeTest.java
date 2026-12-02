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
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Waiting for a turn: start and resume come back once the turn stands still, however it stopped. */
@Timeout(20)
class PluginSessionRuntimeTest {

    private static final AgentDefinition ASSISTANT = new AgentDefinition("assistant", "Helps.", "You help.",
            ModelSettings.ofModel("any"), List.of(ToolBinding.of("bash")), 5, Map.of());
    private static final SessionEventListener NOBODY = event -> { };

    /** The model's next steps: an answer, or a failure to throw; each after a pause, so the wait begins first. */
    private final Deque<Object> script = new ArrayDeque<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request,
                                          TurnEventListener events) {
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
    void a_turn_that_ends_after_the_wait_began_comes_back_completed() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.start(session.id(), "Hi", NOBODY);

            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(turn.outcome().orElseThrow().text()).isEqualTo("Hello.");
        }
    }

    @Test
    void a_turn_that_ended_before_the_wait_began_comes_back_at_once() {
        script.add(TurnMessage.assistant("Hello."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
            Turn ended = runtime.start(session.id(), "Hi", NOBODY);

            // Nothing answered, nothing set going: the turn has long stood still when the wait begins.
            Turn again = runtime.resume(ended.id(), List.of(), NOBODY);

            assertThat(again.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(again.id()).isEqualTo(ended.id());
        }
    }

    @Test
    void a_turn_that_parks_on_a_question_comes_back_waiting_for_the_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.start(session.id(), "Run it", NOBODY);

            assertThat(turn.waitsForAnswer()).isTrue();
            assertThat(turn.interruptions()).hasSize(1);
        }
    }

    @Test
    void a_resumed_turn_that_ends_comes_back_completed() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.start(session.id(), "Run it", NOBODY);

            // Its end is told by a done event, which names the turn: only that wakes the wait.
            Turn ended = runtime.resume(waiting.id(), List.of(InterruptionAnswer.approve("c1")), NOBODY);

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(ended.outcome().orElseThrow().text()).isEqualTo("Ran it.");
        }
    }

    @Test
    void a_resumed_turn_that_asks_again_comes_back_waiting_for_the_new_answer() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c2", "bash", Map.of()))));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.start(session.id(), "Run it twice", NOBODY);

            Turn again = runtime.resume(waiting.id(), List.of(InterruptionAnswer.approve("c1")), NOBODY);

            assertThat(again.waitsForAnswer()).isTrue();
            assertThat(again.interruptions()).singleElement()
                    .satisfies(interruption -> assertThat(interruption.call().callId()).isEqualTo("c2"));
        }
    }

    @Test
    void the_listener_of_start_and_resume_hears_what_the_runtime_tells_of_the_turn_up_to_its_end() {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "bash", Map.of()))));
        script.add(TurnMessage.assistant("Ran it."));
        List<String> started = new CopyOnWriteArrayList<>();
        List<String> resumed = new CopyOnWriteArrayList<>();

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));
            Turn waiting = runtime.start(session.id(), "Run it", event -> started.add(event.kind()));
            runtime.resume(waiting.id(), List.of(InterruptionAnswer.approve("c1")), event -> resumed.add(event.kind()));
        }

        assertThat(started).contains("asking_llm", "approval_requested").last().isEqualTo("waiting");
        assertThat(resumed).contains("approval_resolved", "resumed", "tool_call_result").last().isEqualTo("done");
    }

    @Test
    void ask_throws_a_failed_turn_with_what_went_wrong() {
        script.add(new TurnFailedException(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)"),
                null));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));

            assertThatThrownBy(() -> runtime.ask(session.id(), "Hi"))
                    .isInstanceOfSatisfying(TurnFailedException.class, failed -> assertThat(failed.failure())
                            .isEqualTo(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limit (HTTP 429)")));
        }
    }

    @Test
    void a_turn_that_fails_comes_back_failed() {
        script.add(new IllegalStateException("the model is down"));

        try (SessionRuntime runtime = runtime()) {
            Session session = runtime.sessionService().open(SessionSpec.of(ASSISTANT));

            Turn turn = runtime.start(session.id(), "Hi", NOBODY);

            assertThat(turn.status()).isEqualTo(TurnStatus.FAILED);
        }
    }
}
