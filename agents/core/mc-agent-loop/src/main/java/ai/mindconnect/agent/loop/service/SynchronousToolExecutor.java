package ai.mindconnect.agent.loop.service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCalls;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Runs the tools a {@link ToolResolver} names, on the loop's thread, whatever
 * kind of tool they are. The loop asks for a result in the round after it
 * dispatched the call, so a tool that has returned is kept until then; nothing
 * runs in the background, so there is nothing to cancel.
 *
 * <p>A tool that asks instead of answering holds its call open: it reads as
 * running, so the turn ends waiting for tools; the caller shows each
 * {@linkplain #waitingInterruption() waiting interruption}, {@linkplain #answer
 * answers} it and resumes the turn, and the answer is the call's result.
 */
public final class SynchronousToolExecutor implements AgentRoundToolExecutor {

    private final ToolResolver toolResolver;
    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();
    private final Map<String, Interruption> waiting = new ConcurrentHashMap<>();

    public SynchronousToolExecutor(ToolResolver toolResolver) {
        this.toolResolver = toolResolver;
    }

    /** The calls waiting for an answer from outside, in no particular order. */
    public List<Interruption> waitingInterruption() {
        return List.copyOf(waiting.values());
    }

    /** Gives the waiting call its answer, which is its result when the turn resumes. */
    public void answer(String callId, String answer) {
        if (waiting.remove(callId) == null) {
            throw new IllegalArgumentException("No call " + callId + " is waiting for an answer");
        }
        results.put(callId, ToolResult.ok(answer));
    }

    @Override
    public void execute(String requestId, String sessionId, ToolCalls.Call call) {
        ToolCall toolCall = new ToolCall(call.callId(), call.name(), call.arguments());
        toolResolver.resolve(call.name()).ifPresentOrElse(
                tool -> keep(toolCall, run(tool, toolCall)),
                () -> results.put(call.callId(), ToolResult.failed("No tool named " + call.name())));
    }

    @Override
    public ToolResult result(String sessionId, String callId) {
        if (waiting.containsKey(callId)) return new ToolResult.Running();
        ToolResult result = results.remove(callId);
        return result == null ? new ToolResult.Lost("never dispatched") : result;
    }

    @Override
    public void cancel(String requestId) {
        // A call is over when execute returns; one that waits for an answer is the caller's to drop.
    }

    private void keep(ToolCall call, ToolOutput output) {
        switch (output) {
            case ToolOutput.Completed completed -> results.put(call.callId(),
                    new ToolResult.Finished(completed.text(), completed.failed(), 0));
            case ToolOutput.Interrupted interrupted -> waiting.put(call.callId(),
                    new Interruption(call, interrupted.kind(), interrupted.details()));
            case ToolOutput.Delegated delegated -> results.put(call.callId(),
                    ToolResult.failed("This loop cannot hand a call to other agents"));
        }
    }

    private static ToolOutput run(Tool tool, ToolCall call) {
        try {
            return tool.execute(call);
        } catch (RuntimeException e) {
            return ToolOutput.failed(e.getMessage());
        }
    }
}
