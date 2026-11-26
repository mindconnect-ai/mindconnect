package ai.mindconnect.agent.loop.adapter.function;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.ToolResult;

class FunctionToolExecutorTest {

    private static final FunctionTool ECHO = new FunctionTool(
            new ToolDefinition("echo", "Says it back.", Map.of("type", "object")),
            arguments -> "you said " + arguments.get("text"));
    private static final FunctionTool BROKEN = new FunctionTool(
            new ToolDefinition("broken", "Always fails.", Map.of("type", "object")),
            arguments -> {
                throw new IllegalStateException("out of order");
            });

    @Test
    void offersTheDefinitionsInTheOrderGiven() {
        FunctionToolExecutor executor = new FunctionToolExecutor(List.of(ECHO, BROKEN));

        assertThat(executor.definitions()).extracting(ToolDefinition::name).containsExactly("echo", "broken");
    }

    @Test
    void theFunctionsAnswerIsTheResult() {
        FunctionToolExecutor executor = new FunctionToolExecutor(List.of(ECHO));

        executor.execute("r1", "s1", call("c1", "echo", Map.of("text", "hi")));

        assertThat(executor.result("s1", "c1")).isEqualTo(ToolResult.ok("you said hi"));
    }

    @Test
    void whatTheFunctionThrowsIsAFailedResult() {
        FunctionToolExecutor executor = new FunctionToolExecutor(List.of(BROKEN));

        executor.execute("r1", "s1", call("c1", "broken", Map.of()));

        assertThat(executor.result("s1", "c1")).isEqualTo(ToolResult.failed("out of order"));
    }

    @Test
    void aToolNobodyGaveFails() {
        FunctionToolExecutor executor = new FunctionToolExecutor(List.of(ECHO));

        executor.execute("r1", "s1", call("c1", "missing", Map.of()));

        assertThat(executor.result("s1", "c1")).isEqualTo(ToolResult.failed("No tool named missing"));
    }

    @Test
    void aResultIsHandedOutOnce() {
        FunctionToolExecutor executor = new FunctionToolExecutor(List.of(ECHO));
        executor.execute("r1", "s1", call("c1", "echo", Map.of("text", "hi")));
        executor.result("s1", "c1");

        assertThat(executor.result("s1", "c1")).isInstanceOf(ToolResult.Lost.class);
    }

    private static ToolCalls.Call call(String callId, String name, Map<String, Object> arguments) {
        return new ToolCalls.Call(callId, name, arguments, ToolCalls.State.RUNNABLE);
    }
}
