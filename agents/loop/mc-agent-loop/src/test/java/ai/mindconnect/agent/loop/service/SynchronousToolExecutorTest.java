package ai.mindconnect.agent.loop.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

class SynchronousToolExecutorTest {

    private static final Tool ECHO = Tool.of(
            new ToolDefinition("echo", "Says it back.", Map.of("type", "object")),
            arguments -> "you said " + arguments.get("text"));
    private static final Tool BROKEN = Tool.of(
            new ToolDefinition("broken", "Always fails.", Map.of("type", "object")),
            arguments -> {
                throw new IllegalStateException("out of order");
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

    private final SynchronousToolExecutor executor =
            new SynchronousToolExecutor(ToolResolver.of(List.of(ECHO, BROKEN, ASK, DELEGATE)), task -> {
                if (!task.agentName().equals("reviewer")) throw new IllegalArgumentException("no agent " + task.agentName());
                return "reviewed: " + task.task();
            }, name -> ToolPermission.decide(List.of(), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));

    @Test
    void theToolsAnswerIsTheResult() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "echo", Map.of("text", "hi")));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("you said hi"));
    }

    @Test
    void whatTheToolThrowsIsAFailedResult() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "broken", Map.of()));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.failed("out of order"));
    }

    @Test
    void aToolTheResolverDoesNotKnowFails() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "missing", Map.of()));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.failed("No tool named missing"));
    }

    @Test
    void aResultIsHandedOutOnce() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "echo", Map.of("text", "hi")));
        executor.result(SessionId.of("s1"), "c1");

        assertThat(executor.result(SessionId.of("s1"), "c1")).isInstanceOf(ToolResult.Lost.class);
    }

    @Test
    void a_call_whose_tool_asks_runs_until_it_is_answered_and_the_answer_is_its_result() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "ask", Map.of("question", "Which year?")));

        assertThat(executor.result(SessionId.of("s1"), "c1")).isInstanceOf(ToolResult.Running.class);
        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).containsExactly(new Interruption(TurnId.of("r1"), SessionId.of("s1"), "user_input",
                ToolCall.of("c1", "ask", Map.of("question", "Which year?")), Map.of("question", "Which year?")));

        executor.answer(InterruptionAnswer.text("c1", "2026"));

        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).isEmpty();
        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("2026"));
    }

    @Test
    void an_approval_is_no_answer_to_a_question_which_stays_open() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "ask", Map.of("question", "Which year?")));

        assertThatThrownBy(() -> executor.answer(InterruptionAnswer.approve("c1"))).isInstanceOf(IllegalArgumentException.class);

        assertThat(executor.waitingInterruptions(TurnId.of("r1"))).extracting(Interruption::id).containsExactly("c1");
        assertThat(executor.result(SessionId.of("s1"), "c1")).isInstanceOf(ToolResult.Running.class);
    }

    @Test
    void answering_a_call_that_does_not_wait_is_refused() {
        assertThatThrownBy(() -> executor.answer(InterruptionAnswer.text("c9", "yes"))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void a_call_handed_to_other_agents_fails_while_the_loop_cannot_run_them() {
        SynchronousToolExecutor withoutAgent = new SynchronousToolExecutor(ToolResolver.of(List.of(DELEGATE)), task -> {
            throw new IllegalArgumentException("this loop cannot hand a task to other agents");
        }, name -> ToolPermission.decide(List.of(), PermissionMode.DEFAULT, ToolBinding.of(name), () -> false));
        withoutAgent.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delegate", Map.of()));

        assertThat(withoutAgent.result(SessionId.of("s1"), "c1")).isInstanceOfSatisfying(ToolResult.Finished.class,
                finished -> assertThat(finished.failed()).isTrue());
    }

    @Test
    void the_answer_of_the_agent_a_call_is_handed_to_is_its_result() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delegate", Map.of()));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok("reviewed: review it"));
    }

    @Test
    void several_agents_answer_together_and_one_that_fails_does_not_fail_the_call() {
        executor.execute(TurnId.of("r1"), SessionId.of("s1"), call("c1", "delegate", Map.of("both", true)));

        assertThat(executor.result(SessionId.of("s1"), "c1")).usingRecursiveComparison().ignoringFields("durationMs").isEqualTo(ToolResult.ok(
                "## 1. reviewer\nreviewed: review it\n\n## 2. nobody\nError: no agent nobody"));
    }

    private static ToolCall call(String callId, String name, Map<String, Object> arguments) {
        return ToolCall.of(callId, name, arguments);
    }
}
