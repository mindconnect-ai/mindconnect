package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallFold;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/** A call that needs approval waits as an interruption of its own kind and runs only once allowed. */
class SynchronousToolExecutorApprovalTest {

    private final AtomicInteger deletions = new AtomicInteger();
    private final ToolResolver plain = ToolResolver.of(List.of(
            Tool.of(new ToolDefinition("list_files", "Lists.", Map.of()), arguments -> "a.tmp"),
            Tool.of(new ToolDefinition("delete_file", "Deletes.", Map.of()), arguments -> {
                deletions.incrementAndGet();
                return "deleted " + arguments.get("path");
            })));
    private final ToolResolver gated = new ToolResolver() {
        @Override
        public List<ToolDefinition> toolDefinition() {
            return plain.toolDefinition();
        }

        @Override
        public Optional<Tool> resolve(String name) {
            return plain.resolve(name);
        }

        @Override
        public boolean needsApproval(ToolCall call) {
            return call.toolName().equals("delete_file");
        }
    };
    private final SynchronousToolExecutor executor = new SynchronousToolExecutor(gated, task -> {
        throw new IllegalArgumentException("no agents here");
    });

    @Test
    void aCallThatNeedsNoApprovalRunsAtOnce() {
        executor.execute("r1", "s1", call("c1", "list_files"));

        assertThat(executor.result("s1", "c1")).isEqualTo(ToolResult.ok("a.tmp"));
        assertThat(executor.waitingInterruption("r1")).isEmpty();
    }

    @Test
    void aCallThatNeedsApprovalWaitsAndDoesNotRun() {
        executor.execute("r1", "s1", call("c1", "delete_file"));

        assertThat(executor.result("s1", "c1")).isInstanceOf(ToolResult.Running.class);
        assertThat(executor.waitingInterruption("r1")).singleElement().satisfies(waiting -> {
            assertThat(waiting.id()).isEqualTo("c1");
            assertThat(waiting.kind()).isEqualTo(Interruption.TOOL_APPROVAL);
            assertThat(waiting.turnId()).isEqualTo("r1");
            assertThat(waiting.sessionId()).isEqualTo("s1");
        });
        assertThat(deletions).hasValue(0);
    }

    @Test
    void anApprovedCallRunsAndItsResultIsThere() {
        executor.execute("r1", "s1", call("c1", "delete_file"));

        executor.answer(InterruptionAnswer.approve("c1"));

        assertThat(executor.result("s1", "c1")).isEqualTo(ToolResult.ok("deleted a.tmp"));
        assertThat(executor.waitingInterruption("r1")).isEmpty();
        assertThat(deletions).hasValue(1);
    }

    @Test
    void aDeniedCallFailsWithTheReasonAndNeverRuns() {
        executor.execute("r1", "s1", call("c1", "delete_file"));

        executor.answer(InterruptionAnswer.reject("c1", "keep it"));

        assertThat(executor.result("s1", "c1"))
                .isEqualTo(ToolResult.failed("The user did not approve this call: keep it"));
        assertThat(deletions).hasValue(0);
    }

    @Test
    void a_tool_approved_for_good_is_not_asked_about_again() {
        executor.execute("r1", "s1", call("c1", "delete_file"));
        executor.answer(InterruptionAnswer.approveAlways("c1"));

        executor.execute("r1", "s1", call("c2", "delete_file"));

        assertThat(executor.result("s1", "c2")).isEqualTo(ToolResult.ok("deleted a.tmp"));
    }

    @Test
    void onlyAWaitingCallCanBeDecided() {
        assertThatThrownBy(() -> executor.answer(InterruptionAnswer.approve("c9")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cancellingTheTurnDropsItsWaitingCalls() {
        executor.execute("r1", "s1", call("c1", "delete_file"));

        executor.cancel("r1");

        assertThat(executor.waitingInterruption("r1")).isEmpty();
        assertThat(deletions).hasValue(0);
    }

    private static ToolCallFold.Call call(String callId, String name) {
        return new ToolCallFold.Call(callId, name, Map.of("path", "a.tmp"), ToolCallFold.State.RUNNABLE);
    }
}
