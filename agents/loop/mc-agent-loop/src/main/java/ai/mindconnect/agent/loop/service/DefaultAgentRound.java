package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentRound;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * {@link AgentRound} over the two ports a round needs: either it asks the
 * {@link ModelGateway}, or it advances the open tool calls through the
 * {@link AgentRoundToolExecutor}. Never both — that keeps every round a step
 * the caller can persist, stream and resume.
 *
 * <pre>
 * 1. Open tool calls?  → dispatch, collect results
 * 2. None open?        → ask the model
 * </pre>
 *
 * <p>This is the one place where a model call's instructions and tool offer
 * arise: the instructions as given, followed by what the {@link ToolResolver}
 * adds, and the tools it offers, put together anew for every call. A
 * capability is a resolver, so it reaches both by being handed over once.
 *
 * <p>Cancellation needs nothing here: it is checked between rounds, and into
 * the one long model call the {@link ModelGateway} implementation carries it.
 */
public final class DefaultAgentRound implements AgentRound {

    private final ModelGateway llm;
    private final AgentRoundToolExecutor agentRoundToolExecutor;
    private final Supplier<String> instructions;
    private final ToolResolver toolResolver;
    private final ModelSettings modelSettings;

    /**
     * @param instructions asked for every model call, so they may be rendered
     *                     from a template with what holds at that moment
     * @param toolResolver what the model is offered, and what it adds to the
     *                     instructions; running the calls is the executor's
     * @param modelSettings the agent's model settings, handed to the model with
     *                      every call
     */
    public DefaultAgentRound(ModelGateway llm, AgentRoundToolExecutor agentRoundToolExecutor,
                             Supplier<String> instructions, ToolResolver toolResolver, ModelSettings modelSettings) {
        this.llm = llm;
        this.agentRoundToolExecutor = agentRoundToolExecutor;
        this.instructions = instructions;
        this.toolResolver = toolResolver;
        this.modelSettings = modelSettings;
    }

    @Override
    public RoundOutcome execute(String turnId, String sessionId, List<TurnMessage> history,
                                TurnEventListener turnEventListener) {
        List<TurnMessage> turn = TurnHistory.currentTurn(history);
        return TurnHistory.allToolCallDone(turn)
                ? askModel(turnId, sessionId, history, turnEventListener)
                : advanceCalls(turnId, sessionId, turn);
    }

    @Override
    public void cancel(String turnId) {
        llm.cancel(turnId);
        agentRoundToolExecutor.cancel(turnId);
    }

    @Override
    public List<Interruption> waitingInterruptions(String turnId) {
        return agentRoundToolExecutor.waitingInterruptions(turnId);
    }

    @Override
    public void answer(InterruptionAnswer answer) {
        agentRoundToolExecutor.answer(answer);
    }

    private RoundOutcome askModel(String turnId, String sessionId, List<TurnMessage> history,
                                  TurnEventListener turnEventListener) {
        turnEventListener.onEvent(new TurnStreamEvent.AskingLlm());
        LlmAnswer answer = llm.ask(turnId, sessionId, prompt(history), turnEventListener);
        return new RoundOutcome(answer.messages(), outcomeOf(answer), answer.usage(), List.of());
    }

    private LlmPrompt prompt(List<TurnMessage> history) {
        String text = instructions.get();
        return new LlmPrompt(modelSettings, text == null ? "" : text, toolResolver.toolDefinitions(), history);
    }

    private static RoundOutcome.Outcome outcomeOf(LlmAnswer answer) {
        if (answer.truncated()) return RoundOutcome.Outcome.TRUNCATED;
        boolean callsRequested = answer.messages().stream()
                .anyMatch(m -> m.type() == TurnMessage.Type.TOOL_CALL);
        return callsRequested ? RoundOutcome.Outcome.CALLS_REQUESTED : RoundOutcome.Outcome.ANSWERED;
    }

    private RoundOutcome advanceCalls(String turnId, String sessionId, List<TurnMessage> turn) {
        List<TurnMessage> added = new ArrayList<>();
        List<String> running = new ArrayList<>();
        boolean advanced = false;

        for (ToolCall call : TurnHistory.runningToolCalls(turn)) {
            TurnMessage output = collect(sessionId, call);
            if (output == null) {
                running.add(call.callId());
            } else {
                added.add(output);
                advanced = true;
            }
        }
        for (ToolCall call : TurnHistory.runnableToolCalls(turn)) {
            // Marker BEFORE the dispatch reaches anyone — the caller
            // persists `added` in this order before the next round.
            // Approval is the TOOL TASK's business (the gate): a
            // gated call is dispatched like any other and simply
            // takes as long as the human takes.
            added.add(TurnMessage.dispatched(call.callId()));
            agentRoundToolExecutor.execute(turnId, sessionId, call);
            advanced = true;
        }
        RoundOutcome.Outcome outcome = advanced
                ? RoundOutcome.Outcome.TOOLS_ADVANCED
                : RoundOutcome.Outcome.WAITING;
        return new RoundOutcome(added, outcome, Usage.ZERO, running);
    }

    /** Collect a result. {@code null} means: still running, the next round asks again. */
    private TurnMessage collect(String sessionId, ToolCall call) {
        return switch (agentRoundToolExecutor.result(sessionId, call.callId())) {
            case ToolResult.Finished finished ->
                    TurnMessage.toolResult(call.callId(), call.toolName(), finished.output(), finished.failed())
                            .with("durationMs", finished.durationMs());
            case ToolResult.Lost lost -> TurnMessage.toolResult(call.callId(), call.toolName(),
                    "Error: tool call was interrupted before completion: " + lost.reason(), true);
            case ToolResult.Running ignored -> null;
        };
    }
}
