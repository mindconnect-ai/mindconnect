package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Runs the tools a {@link ToolResolver} names, on the loop's thread, whatever
 * kind of tool they are. The loop asks for a result in the round after it
 * dispatched the call, so a tool that has returned is kept until then; nothing
 * runs in the background, so cancelling only drops the calls that wait for an
 * answer.
 *
 * <p>A call that waits for a person is held as an {@link Interruption}: one a
 * {@link ToolPermission} says to ask about waits before it runs ({@link Interruption#TOOL_APPROVAL}),
 * one whose tool asked instead of answering waits after. Either reads as
 * running, so the turn ends waiting for tools; the caller answers each and
 * resumes the turn. An approval runs the call or refuses it, every other
 * answer is the call's result; an answer of another kind than the question
 * ({@link InterruptionAnswer#decidesApproval()}) is refused and the call
 * waits on.
 *
 * <p>A call whose tool hands its work to other agents runs each of them
 * through the {@link AgentRunner}, one after the other, and their answers are
 * the call's one result; it failed when every agent did.
 */
public final class SynchronousToolExecutor implements AgentRoundToolExecutor {

    private final ToolResolver toolResolver;
    private final AgentRunner agentRunner;
    private final Function<String, ToolPermission.Decision> permission;
    private final Map<String, ToolResult> results = new ConcurrentHashMap<>();
    private final Map<String, Interruption> waiting = new ConcurrentHashMap<>();
    /** The tools a person allowed for good: theirs is asked about no more while this executor lives. */
    private final Set<String> alwaysApproved = ConcurrentHashMap.newKeySet();
    /** The calls a person refused, with the refusal: the same call again in the same turn is not asked about. */
    private final Map<Refused, ToolResult> refused = new ConcurrentHashMap<>();

    private record Refused(TurnId turnId, String tool, Map<String, Object> arguments) {
        static Refused of(TurnId turnId, ToolCall call) {
            return new Refused(turnId, call.tool(), call.canonicalArguments());
        }
    }

    /** @param permission what a call under a name on offer does ({@link ToolPermission#decide}) */
    public SynchronousToolExecutor(ToolResolver toolResolver, AgentRunner agentRunner,
                                   Function<String, ToolPermission.Decision> permission) {
        this.toolResolver = toolResolver;
        this.agentRunner = agentRunner;
        this.permission = permission;
    }

    @Override
    public void execute(TurnId turnId, SessionId sessionId, ToolCall call) {
        ToolResult refusal = refused.get(Refused.of(turnId, call));
        if (refusal != null) {
            results.put(call.callId(), refusal);
            return;
        }
        ToolPermission.Decision decision = permission.apply(call.toolName());
        if (decision == ToolPermission.Decision.DENY) {
            results.put(call.callId(), notOffered(call));
            return;
        }
        // "Allow always" counts for a tool that confirms, never for one that asks every time.
        if (decision == ToolPermission.Decision.ASK
                || decision == ToolPermission.Decision.CONFIRM && !alwaysApproved.contains(call.tool())) {
            waiting.put(call.callId(), new Interruption(turnId, sessionId, Interruption.TOOL_APPROVAL, call,
                    Map.of("tool", call.toolName(), Interruption.ARGUMENTS, call.arguments(),
                            Interruption.FOR_SESSION, decision == ToolPermission.Decision.CONFIRM)));
            return;
        }
        run(turnId, sessionId, call);
    }

    @Override
    public ToolResult result(SessionId sessionId, String callId) {
        if (waiting.containsKey(callId)) return new ToolResult.Running();
        ToolResult result = results.remove(callId);
        return result == null ? new ToolResult.Lost("never dispatched") : result;
    }

    @Override
    public void cancel(TurnId turnId) {
        // A call is over when execute returns; one that waits for an answer waits no longer.
        waiting.values().removeIf(interruption -> interruption.turnId().equals(turnId));
        turnEnded(turnId);
    }

    @Override
    public void turnEnded(TurnId turnId) {
        refused.keySet().removeIf(call -> call.turnId().equals(turnId));
    }

    @Override
    public List<Interruption> waitingInterruptions(TurnId turnId) {
        return waiting.values().stream().filter(interruption -> interruption.turnId().equals(turnId)).toList();
    }

    @Override
    public void answer(InterruptionAnswer answer) {
        Interruption interruption = waiting.get(answer.interruptionId());
        if (interruption == null) {
            throw new IllegalArgumentException("No call " + answer.interruptionId() + " is waiting for an answer");
        }
        boolean approval = Interruption.TOOL_APPROVAL.equals(interruption.kind());
        if (approval != answer.decidesApproval()) {
            throw new IllegalArgumentException("Call " + answer.interruptionId() + " asks for "
                    + (approval ? "an approval, which a reply in words does not decide" : "a reply, which an approval is not"));
        }
        waiting.remove(answer.interruptionId());
        if (!approval) {
            results.put(interruption.id(), ToolResult.ok(answer.text().orElse("")));
        } else if (answer.approved()) {
            if (answer.remember()) {
                alwaysApproved.add(interruption.call().tool());
            }
            run(interruption.turnId(), interruption.sessionId(), interruption.call());
        } else {
            ToolResult refusal = ToolResult.failed(answer.refusal());
            refused.put(Refused.of(interruption.turnId(), interruption.call()), refusal);
            results.put(interruption.id(), refusal);
        }
    }

    private void run(TurnId turnId, SessionId sessionId, ToolCall call) {
        toolResolver.resolve(call.toolName()).ifPresentOrElse(
                tool -> {
                    long started = System.nanoTime();
                    keep(turnId, sessionId, call, outputOf(tool, call), started);
                },
                () -> results.put(call.callId(), notOffered(call)));
    }

    private static ToolResult notOffered(ToolCall call) {
        return ToolResult.failed("No tool named " + call.toolName());
    }

    /** @param started when the call began, as {@link System#nanoTime}: a result carries how long it took, sub-agents included */
    private void keep(TurnId turnId, SessionId sessionId, ToolCall call, ToolOutput output, long started) {
        switch (output) {
            case ToolOutput.Completed completed -> results.put(call.callId(),
                    new ToolResult.Finished(completed.text(), completed.failed(), millisSince(started)));
            case ToolOutput.Interrupted interrupted -> waiting.put(call.callId(),
                    new Interruption(turnId, sessionId, interrupted.kind(), call, interrupted.details()));
            case ToolOutput.Delegated delegated -> results.put(call.callId(), handedOn(delegated, started));
        }
    }

    private ToolResult handedOn(ToolOutput.Delegated delegated, long started) {
        List<String> answers = new ArrayList<>();
        int failed = 0;
        for (AgentTask task : delegated.agentTasks()) {
            try {
                answers.add(agentRunner.run(task));
            } catch (RuntimeException e) {
                failed++;
                answers.add("Error: " + e.getMessage());
            }
        }
        String text = ToolOutput.Delegated.together(
                delegated.agentTasks().stream().map(AgentTask::agentName).toList(), answers);
        return new ToolResult.Finished(text, failed == delegated.agentTasks().size(), millisSince(started));
    }

    private static long millisSince(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    private static ToolOutput outputOf(Tool tool, ToolCall call) {
        try {
            return tool.execute(call);
        } catch (RuntimeException e) {
            return ToolOutput.failed(e.getMessage());
        }
    }
}
