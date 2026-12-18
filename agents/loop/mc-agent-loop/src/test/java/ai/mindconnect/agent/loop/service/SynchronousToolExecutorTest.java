package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.memory.InMemoryTurnJournal;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/** The executor keeps nothing: what a call asks and ends with is in the journal its listener writes. */
class SynchronousToolExecutorTest {

    private static final TurnId R1 = TurnId.of("r1");
    private static final SessionId S1 = SessionId.of("s1");

    private static final Tool ECHO = Tool.of(
            new ToolDefinition("echo", "Says it back.", Map.of("type", "object")),
            arguments -> "you said " + arguments.get("text"));
    private static final Tool BROKEN = Tool.of(
            new ToolDefinition("broken", "Always fails.", Map.of("type", "object")),
            arguments -> {
                throw new IllegalStateException("out of order");
            });
    private static final Tool SLOW = Tool.of(
            new ToolDefinition("slow", "Takes its time.", Map.of("type", "object")),
            arguments -> {
                try {
                    Thread.sleep(30);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "done";
            });
    private static final Tool ASK = new Tool() {
        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("ask", "Asks the user.", Map.of("type", "object"));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return ToolOutput.interrupt("user_input", Map.of("question", call.arguments().get("question")));
        }
    };
    private static final Tool DELEGATE = new Tool() {
        @Override
        public ToolDefinition definition() {
            return new ToolDefinition("delegate", "Hands the task on.", Map.of("type", "object"));
        }

        @Override
        public ToolOutput execute(ToolCall call) {
            return call.arguments().containsKey("both")
                    ? ToolOutput.delegate(new AgentTask("reviewer", "review it", null, false, false), new AgentTask("nobody", "help", null, false, false))
                    : ToolOutput.delegate(new AgentTask("reviewer", "review it", null, false, false));
        }
    };

    private final InMemoryTurnJournal journal = new InMemoryTurnJournal();
    private final SynchronousToolExecutor executor =
            new SynchronousToolExecutor(ToolResolver.of(List.of(ECHO, BROKEN, SLOW, ASK, DELEGATE)), task -> {
                if (!task.agentName().equals("reviewer")) throw new IllegalArgumentException("no agent " + task.agentName());
                return "reviewed: " + task.task();
            }, name -> ToolPermission.decide(List.of(), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));

    @Test
    void theToolsAnswerIsTheResult() {
        made(call("c1", "echo", Map.of("text", "hi")));

        assertThat(result("c1").text()).isEqualTo("you said hi");
        assertThat(result("c1").failed()).isFalse();
        assertThat(result("c1").turnId()).isEqualTo(R1);
        assertThat(result("c1").toolName()).contains("echo");
    }

    @Test
    void whatTheToolThrowsIsAFailedResult() {
        made(call("c1", "broken", Map.of()));

        assertThat(result("c1").text()).isEqualTo("out of order");
        assertThat(result("c1").failed()).isTrue();
    }

    @Test
    void aToolTheResolverDoesNotKnowFails() {
        made(call("c1", "missing", Map.of()));

        assertThat(result("c1").text()).isEqualTo("No tool named missing");
        assertThat(result("c1").failed()).isTrue();
        assertThat(result("c1").duration()).isEmpty();
    }

    @Test
    void the_result_is_written_through_the_listener_with_how_long_the_tool_ran() {
        made(call("c1", "slow", Map.of()));

        assertThat(result("c1").duration()).hasValueSatisfying(ran ->
                assertThat(ran).isGreaterThanOrEqualTo(Duration.ofMillis(30)).isLessThan(Duration.ofSeconds(10)));
    }

    @Test
    void the_executor_remembers_no_call_and_takes_one_it_heard_nothing_of_for_lost() {
        made(call("c1", "echo", Map.of("text", "hi")));

        // Whatever was handed on and left no word broke off: nothing here would know better.
        assertThat(executor.lost("c1")).isPresent();
        assertThat(executor.lost("c9")).isPresent();
    }

    @Test
    void a_call_whose_tool_asks_leaves_its_question_in_the_journal_and_the_answer_is_its_result() {
        ToolCall call = call("c1", "ask", Map.of("question", "Which year?"));
        made(call);

        assertThat(journal.load()).extracting(TurnMessage::type)
                .containsExactly(TurnMessage.Type.TOOL_CALL, TurnMessage.Type.INTERRUPTION);
        assertThat(TurnHistory.openInterruptions(S1, journal.load())).containsExactly(
                new Interruption(R1, S1, "user_input", call, Map.of("question", "Which year?"),
                        journal.load().getLast().id(), null));

        assertThat(TurnHistory.stateOf(journal.load(), call)).isInstanceOf(ToolCallState.Waits.class);

        answer(InterruptionAnswer.text("c1", "2026"));
        handOn(call);

        assertThat(TurnHistory.openInterruptions(S1, journal.load())).isEmpty();
        assertThat(result("c1").text()).isEqualTo("2026");
        assertThat(result("c1").failed()).isFalse();
        assertThat(result("c1").duration()).isEmpty();
    }

    @Test
    void a_call_handed_to_other_agents_fails_while_the_loop_cannot_run_them() {
        SynchronousToolExecutor withoutAgent = new SynchronousToolExecutor(ToolResolver.of(List.of(DELEGATE)), task -> {
            throw new IllegalArgumentException("this loop cannot hand a task to other agents");
        }, name -> ToolPermission.decide(List.of(), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));
        ToolCall call = call("c1", "delegate", Map.of());
        journal.append(List.of(TurnMessage.toolCalls(List.of(call)).inTurn(R1)));

        withoutAgent.execute(R1, S1, call, (ToolCallState.GoesOn) TurnHistory.stateOf(journal.load(), call),
                new JournalToolCallListener(journal));

        assertThat(result("c1").failed()).isTrue();
    }

    @Test
    void the_answer_of_the_agent_a_call_is_handed_to_is_its_result() {
        made(call("c1", "delegate", Map.of()));

        assertThat(result("c1").text()).isEqualTo("reviewed: review it");
        assertThat(result("c1").failed()).isFalse();
    }

    @Test
    void several_agents_answer_together_and_one_that_fails_does_not_fail_the_call() {
        made(call("c1", "delegate", Map.of("both", true)));

        assertThat(result("c1").text()).isEqualTo(
                "## 1. reviewer\nreviewed: review it\n\n## 2. nobody\nError: no agent nobody");
        assertThat(result("c1").failed()).isFalse();
    }

    /** The model asks for the call and the executor is handed it, as a round does. */
    private void made(ToolCall call) {
        journal.append(List.of(TurnMessage.toolCalls(List.of(call)).inTurn(R1)));
        handOn(call);
    }

    /** Hands the call on as it stands: it goes on, or the test asked too early. */
    private void handOn(ToolCall call) {
        executor.execute(R1, S1, call, (ToolCallState.GoesOn) TurnHistory.stateOf(journal.load(), call),
                new JournalToolCallListener(journal));
    }

    private void answer(InterruptionAnswer answer) {
        answer.writeOnto(TurnHistory.questionFor(journal.load(), answer).orElseThrow(), false,
                journal::updateMessageMetadata).orElseThrow();
    }

    private TurnMessage result(String callId) {
        return TurnHistory.resultOf(journal.load(), callId).orElseThrow();
    }

    private static ToolCall call(String callId, String name, Map<String, Object> arguments) {
        return ToolCall.of(callId, name, arguments);
    }
}
