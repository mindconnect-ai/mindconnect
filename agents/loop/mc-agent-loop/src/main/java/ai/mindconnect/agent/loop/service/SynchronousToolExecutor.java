package ai.mindconnect.agent.loop.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentTask;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.AgentRunner;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.loop.port.out.ToolResolver;

/**
 * Runs the tools a {@link ToolResolver} names, on the loop's thread, whatever
 * kind of tool they are: a call handed to it has asked or ended when
 * {@link #execute} returns, and the {@link ToolCallListener} was told which.
 * Nothing runs in the background, and nothing of a call is remembered here —
 * how it stands, the round reads from the turn's messages and says with each
 * call ({@link ToolCallState}).
 *
 * <p>A call that has to wait for a person asks: one a {@link ToolPermission}
 * says to ask about, before it runs ({@link Interruption#TOOL_APPROVAL}); one
 * whose tool asked instead of answering, after. The turn ends waiting, the
 * caller answers and resumes it, and the round hands the call on again: an
 * approval runs the call unless a rule denies its tool by then, a rejection is
 * its result, and every other answer is the call's result as it is.
 *
 * <p>A call whose tool hands its work to other agents runs each of them
 * through the {@link AgentRunner}, one after the other, and their answers are
 * the call's one result; it failed when every agent did.
 */
public final class SynchronousToolExecutor implements AgentRoundToolExecutor {

    private final ToolResolver toolResolver;
    private final AgentRunner agentRunner;
    private final Function<String, ToolPermission.Decision> permission;
    /**
     * The tools a person allowed for good: the bare loop's stand-in for the approvals a session
     * remembers. A loop has no session to keep them with, so they hold while this executor lives
     * and a loop made anew asks again.
     */
    private final Set<String> alwaysApproved = ConcurrentHashMap.newKeySet();

    /** @param permission what a call under a name on offer does ({@link ToolPermission#decide}) */
    public SynchronousToolExecutor(ToolResolver toolResolver, AgentRunner agentRunner,
                                   Function<String, ToolPermission.Decision> permission) {
        this.toolResolver = toolResolver;
        this.agentRunner = agentRunner;
        this.permission = permission;
    }

    @Override
    public void execute(TurnId turnId, SessionId sessionId, ToolCall call, ToolCallState.GoesOn state,
                        ToolCallListener listener) {
        Execution execution = new Execution(turnId, sessionId, call, listener);
        switch (state) {
            case ToolCallState.Ends ends -> execution.ended(ends.output(), Optional.empty());
            case ToolCallState.Runs runs -> decided(execution, runs.approval());
        }
    }

    /** A call runs to its end inside {@link #execute}: one that neither asked nor ended there broke off. */
    @Override
    public Optional<String> lost(String callId) {
        return Optional.of("its execution ended without a result");
    }

    @Override
    public void cancel(TurnId turnId) {
        // A call is over when execute returns: nothing is underway to stop.
    }

    /** One call handed on, and whom to tell what becomes of it. */
    private record Execution(TurnId turnId, SessionId sessionId, ToolCall call, ToolCallListener listener) {

        void asked(ToolOutput.Interrupted question) {
            listener.onAsked(turnId, sessionId, call, question);
        }

        void ended(ToolOutput.Completed output, Optional<Duration> ran) {
            listener.onEnded(turnId, sessionId, call, output, ran);
        }
    }

    /**
     * A call the model just made, or one somebody approved: the rules decide first, as a session's do
     * when a call is made and again when an approved call is woken — a rule that came to deny the tool
     * after the question refuses it, approval or not. Else an approved call runs, and its tool is
     * remembered where the approval says so and the decision lets it count; every other call runs or
     * asks for approval first.
     */
    private void decided(Execution execution, Optional<InterruptionAnswer> approval) {
        ToolCall call = execution.call();
        ToolPermission.Decision decision = permission.apply(call.toolName());
        if (decision == ToolPermission.Decision.DENY) {
            execution.ended(new ToolOutput.Completed("Error: " + call.toolName() + " is not permitted here", true),
                    Optional.empty());
            return;
        }
        // "Allow always" counts for a tool that confirms, never for one that asks every time.
        if (approval.isPresent()) {
            if (decision == ToolPermission.Decision.CONFIRM && approval.get().remember().isPresent()) {
                alwaysApproved.add(call.tool());
            }
        } else if (decision == ToolPermission.Decision.ASK
                || decision == ToolPermission.Decision.CONFIRM && !alwaysApproved.contains(call.tool())) {
            execution.asked(new ToolOutput.Interrupted(Interruption.TOOL_APPROVAL,
                    Map.of("tool", call.toolName(), Interruption.ARGUMENTS, call.arguments(),
                            Interruption.FOR_SESSION, decision == ToolPermission.Decision.CONFIRM)));
            return;
        }
        run(execution);
    }

    /** Runs the tool and tells what came of it, with how long it took, sub-agents included. */
    private void run(Execution execution) {
        ToolCall call = execution.call();
        Optional<Tool> tool = toolResolver.resolve(call.toolName());
        if (tool.isEmpty()) {
            execution.ended(notOffered(call), Optional.empty());
            return;
        }
        long started = System.nanoTime();
        switch (outputOf(tool.get(), call)) {
            case ToolOutput.Completed completed -> execution.ended(completed, Optional.of(since(started)));
            case ToolOutput.Interrupted interrupted -> execution.asked(interrupted);
            case ToolOutput.Delegated delegated -> execution.ended(handedOn(delegated), Optional.of(since(started)));
        }
    }

    private static ToolOutput.Completed notOffered(ToolCall call) {
        return new ToolOutput.Completed("No tool named " + call.toolName(), true);
    }

    private ToolOutput.Completed handedOn(ToolOutput.Delegated delegated) {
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
        return new ToolOutput.Completed(text, failed == delegated.agentTasks().size());
    }

    private static Duration since(long started) {
        return Duration.ofNanos(System.nanoTime() - started);
    }

    private static ToolOutput outputOf(Tool tool, ToolCall call) {
        try {
            return tool.execute(call);
        } catch (RuntimeException e) {
            return ToolOutput.failed(e.getMessage());
        }
    }
}
