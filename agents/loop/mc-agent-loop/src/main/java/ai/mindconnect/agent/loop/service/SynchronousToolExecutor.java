package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallFold;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Runs the tools a {@link ToolResolver} names, on the loop's thread, whatever
 * kind of tool they are. The loop asks for a result in the round after it
 * dispatched the call, so a tool that has returned is kept until then; nothing
 * runs in the background, so there is nothing to cancel.
 *
 * <p>A call that waits for a person is held as an {@link Interruption}: one a
 * {@link PermissionRule} says to ask about waits before it runs ({@link Interruption#TOOL_APPROVAL}),
 * one whose tool asked instead of answering waits after. Either reads as
 * running, so the turn ends waiting for tools; the caller answers each and
 * resumes the turn. An approval runs the call or refuses it, every other
 * answer is the call's result.
 *
 * <p>A call whose tool hands its work to other agents runs each of them
 * through the {@link AgentRunner}, one after the other, and their answers are
 * the call's one result; it failed when every agent did.
 */
public final class SynchronousToolExecutor implements AgentRoundToolExecutor {

    private final ToolResolver toolResolver;
    private final AgentRunner agentRunner;
    private final List<PermissionRule> permissionRule;
    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();
    private final Map<String, Interruption> waiting = new ConcurrentHashMap<>();
    /** The tools a person allowed for good: theirs is asked about no more while this executor lives. */
    private final Set<String> alwaysApproved = ConcurrentHashMap.newKeySet();

    /** @param permissionRule which calls wait for a person to allow them; a tool no rule names runs */
    public SynchronousToolExecutor(ToolResolver toolResolver, AgentRunner agentRunner,
                                   List<PermissionRule> permissionRule) {
        this.toolResolver = toolResolver;
        this.agentRunner = agentRunner;
        this.permissionRule = List.copyOf(permissionRule);
    }

    @Override
    public void execute(String requestId, String sessionId, ToolCallFold.Call call) {
        ToolCall toolCall = new ToolCall(call.callId(), call.name(), call.arguments());
        if (asks(toolCall.toolName()) && !alwaysApproved.contains(toolCall.toolName())) {
            waiting.put(call.callId(), new Interruption(requestId, sessionId, Interruption.TOOL_APPROVAL, toolCall,
                    Map.of("tool", toolCall.toolName(), "arguments", toolCall.arguments())));
            return;
        }
        run(requestId, sessionId, toolCall);
    }

    @Override
    public ToolResult result(String sessionId, String callId) {
        if (waiting.containsKey(callId)) return new ToolResult.Running();
        ToolResult result = results.remove(callId);
        return result == null ? new ToolResult.Lost("never dispatched") : result;
    }

    @Override
    public void cancel(String requestId) {
        // A call is over when execute returns; one that waits for an answer waits no longer.
        waiting.values().removeIf(interruption -> interruption.turnId().equals(requestId));
    }

    @Override
    public List<Interruption> waitingInterruption(String requestId) {
        return waiting.values().stream().filter(interruption -> interruption.turnId().equals(requestId)).toList();
    }

    @Override
    public void answer(InterruptionAnswer answer) {
        Interruption interruption = waiting.remove(answer.interruptionId());
        if (interruption == null) {
            throw new IllegalArgumentException("No call " + answer.interruptionId() + " is waiting for an answer");
        }
        Object said = answer.answer().get(InterruptionAnswer.TEXT);
        if (!Interruption.TOOL_APPROVAL.equals(interruption.kind())) {
            results.put(interruption.id(), ToolResult.ok(said == null ? "" : String.valueOf(said)));
        } else if (Boolean.TRUE.equals(answer.answer().get(InterruptionAnswer.APPROVED))) {
            if (Boolean.TRUE.equals(answer.answer().get(InterruptionAnswer.REMEMBER))) {
                alwaysApproved.add(interruption.call().toolName());
            }
            run(interruption.turnId(), interruption.sessionId(), interruption.call());
        } else {
            results.put(interruption.id(), ToolResult.failed(
                    "The user did not approve this call" + (said == null ? "." : ": " + said)));
        }
    }

    private void run(String requestId, String sessionId, ToolCall call) {
        toolResolver.resolve(call.toolName()).ifPresentOrElse(
                tool -> keep(requestId, sessionId, call, outputOf(tool, call)),
                () -> results.put(call.callId(), ToolResult.failed("No tool named " + call.toolName())));
    }

    private void keep(String requestId, String sessionId, ToolCall call, ToolOutput output) {
        switch (output) {
            case ToolOutput.Completed completed -> results.put(call.callId(),
                    new ToolResult.Finished(completed.text(), completed.failed(), 0));
            case ToolOutput.Interrupted interrupted -> waiting.put(call.callId(),
                    new Interruption(requestId, sessionId, interrupted.kind(), call, interrupted.details()));
            case ToolOutput.Delegated delegated -> results.put(call.callId(), handedOn(delegated));
        }
    }

    private ToolResult handedOn(ToolOutput.Delegated delegated) {
        List<String> answer = new ArrayList<>();
        int failed = 0;
        for (AgentTask task : delegated.agentTask()) {
            try {
                answer.add(agentRunner.run(task));
            } catch (RuntimeException e) {
                failed++;
                answer.add("Error: " + e.getMessage());
            }
        }
        String text = ToolOutput.Delegated.together(
                delegated.agentTask().stream().map(AgentTask::agentName).toList(), answer);
        return new ToolResult.Finished(text, failed == delegated.agentTask().size(), 0);
    }

    private boolean asks(String toolName) {
        return PermissionRule.effectOf(permissionRule, toolName, PermissionEffect.ALLOW) == PermissionEffect.ASK;
    }

    private static ToolOutput outputOf(Tool tool, ToolCall call) {
        try {
            return tool.execute(call);
        } catch (RuntimeException e) {
            return ToolOutput.failed(e.getMessage());
        }
    }
}
