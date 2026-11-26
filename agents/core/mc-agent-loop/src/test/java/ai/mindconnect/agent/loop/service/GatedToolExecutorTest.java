package ai.mindconnect.agent.loop.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

class GatedToolExecutorTest {

    private final AtomicInteger deletions = new AtomicInteger();
    private final ToolResolver tools = ToolResolver.of(List.of(
            Tool.of(new ToolDefinition("list_files", "Lists.", Map.of()), arguments -> "a.tmp"),
            Tool.of(new ToolDefinition("delete_file", "Deletes.", Map.of()), arguments -> {
                deletions.incrementAndGet();
                return "deleted " + arguments.get("path");
            })));
    private final GatedToolExecutor gate = new GatedToolExecutor(new SynchronousToolExecutor(tools),
            call -> call.name().equals("delete_file"));

    @Test
    void aCallThatNeedsNoApprovalRunsAtOnce() {
        gate.execute("r1", "s1", call("c1", "list_files"));

        assertThat(gate.result("s1", "c1")).isEqualTo(ToolResult.ok("a.tmp"));
        assertThat(gate.pending()).isEmpty();
    }

    @Test
    void aCallThatNeedsApprovalWaitsAndDoesNotRun() {
        gate.execute("r1", "s1", call("c1", "delete_file"));

        assertThat(gate.result("s1", "c1")).isInstanceOf(ToolResult.Running.class);
        assertThat(gate.pending()).extracting(ToolCalls.Call::callId).containsExactly("c1");
        assertThat(deletions).hasValue(0);
    }

    @Test
    void anApprovedCallRunsAndItsResultIsThere() {
        gate.execute("r1", "s1", call("c1", "delete_file"));

        gate.approve("c1");

        assertThat(gate.result("s1", "c1")).isEqualTo(ToolResult.ok("deleted a.tmp"));
        assertThat(gate.pending()).isEmpty();
        assertThat(deletions).hasValue(1);
    }

    @Test
    void aDeniedCallFailsWithTheReasonAndNeverRuns() {
        gate.execute("r1", "s1", call("c1", "delete_file"));

        gate.deny("c1", "keep it");

        assertThat(gate.result("s1", "c1")).isEqualTo(ToolResult.failed("Denied by the user: keep it"));
        assertThat(deletions).hasValue(0);
    }

    @Test
    void onlyAWaitingCallCanBeDecided() {
        assertThatThrownBy(() -> gate.approve("c9")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void cancellingTheTurnDropsItsWaitingCalls() {
        gate.execute("r1", "s1", call("c1", "delete_file"));

        gate.cancel("r1");

        assertThat(gate.pending()).isEmpty();
    }

    private static ToolCalls.Call call(String callId, String name) {
        return new ToolCalls.Call(callId, name, Map.of("path", "a.tmp"), ToolCalls.State.RUNNABLE);
    }
}
