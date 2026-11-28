package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolCallFold;
import ai.mindconnect.agent.loop.domain.ToolResult;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentRound;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.LlmProvider;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * {@link AgentRound} over the two ports a round needs: either it asks the
 * {@link LlmProvider}, or it advances the open tool calls through the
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
 * the one long model call the {@link LlmProvider} implementation carries it.
 */
public final class DefaultAgentRound implements AgentRound {

    private final LlmProvider llm;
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
    public DefaultAgentRound(LlmProvider llm, AgentRoundToolExecutor agentRoundToolExecutor,
                             Supplier<String> instructions, ToolResolver toolResolver, ModelSettings modelSettings) {
        this.llm = llm;
        this.agentRoundToolExecutor = agentRoundToolExecutor;
        this.instructions = instructions;
        this.toolResolver = toolResolver;
        this.modelSettings = modelSettings;
    }

    @Override
    public RoundOutcome execute(String requestId, String sessionId, List<TurnMessage> history,
                                TurnEventListener events) {
        ToolCallFold toolCalls = ToolCallFold.of(ToolCallFold.episode(history));
        return toolCalls.allDone()
                ? askModel(requestId, sessionId, history, events)
                : advanceCalls(requestId, sessionId, toolCalls);
    }

    @Override
    public void cancel(String requestId) {
        llm.cancel(requestId);
        agentRoundToolExecutor.cancel(requestId);
    }

    @Override
    public List<Interruption> waitingInterruption(String requestId) {
        return agentRoundToolExecutor.waitingInterruption(requestId);
    }

    @Override
    public void answer(InterruptionAnswer answer) {
        agentRoundToolExecutor.answer(answer);
    }

    private RoundOutcome askModel(String requestId, String sessionId, List<TurnMessage> history,
                                  TurnEventListener events) {
        events.onEvent(new TurnStreamEvent.AskingLlm());
        LlmAnswer answer = llm.ask(requestId, sessionId, prompt(history), events);
        return new RoundOutcome(answer.message(), outcomeOf(answer), answer.usage(), List.of());
    }

    private LlmPrompt prompt(List<TurnMessage> history) {
        String text = Stream.of(instructions.get(), toolResolver.instructions())
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining("\n\n"));
        return new LlmPrompt(modelSettings, text, toolResolver.toolDefinition(), history);
    }

    private static RoundOutcome.Outcome outcomeOf(LlmAnswer answer) {
        if (answer.truncated()) return RoundOutcome.Outcome.TRUNCATED;
        boolean callsRequested = answer.message().stream()
                .anyMatch(m -> m.type() == TurnMessage.Type.TOOL_CALL);
        return callsRequested ? RoundOutcome.Outcome.CALLS_REQUESTED : RoundOutcome.Outcome.ANSWERED;
    }

    private RoundOutcome advanceCalls(String requestId, String sessionId, ToolCallFold toolCalls) {
        List<TurnMessage> added = new ArrayList<>();
        List<String> running = new ArrayList<>();
        boolean advanced = false;

        for (ToolCallFold.Call call : toolCalls.open()) {
            switch (call.state()) {
                case RUNNABLE -> {
                    // Marker BEFORE the dispatch reaches anyone — the caller
                    // persists `added` in this order before the next round.
                    // Approval is the TOOL TASK's business (the gate): a
                    // gated call is dispatched like any other and simply
                    // takes as long as the human takes.
                    added.add(TurnMessage.dispatched(call.callId()));
                    agentRoundToolExecutor.execute(requestId, sessionId, call);
                    advanced = true;
                }
                case RUNNING -> {
                    TurnMessage output = collect(sessionId, call);
                    if (output == null) {
                        running.add(call.callId());
                    } else {
                        added.add(output);
                        advanced = true;
                    }
                }
                case DONE -> { }
            }
        }
        RoundOutcome.Outcome outcome = advanced
                ? RoundOutcome.Outcome.TOOLS_ADVANCED
                : RoundOutcome.Outcome.WAITING;
        return new RoundOutcome(added, outcome, Usage.ZERO, running);
    }

    /** Collect a result. {@code null} means: still running, the next round asks again. */
    private TurnMessage collect(String sessionId, ToolCallFold.Call call) {
        return switch (agentRoundToolExecutor.result(sessionId, call.callId())) {
            case ToolResult.Finished finished ->
                    TurnMessage.toolResult(call.callId(), call.name(), finished.output(), finished.failed())
                            .with("durationMs", finished.durationMs());
            case ToolResult.Lost lost -> TurnMessage.toolResult(call.callId(), call.name(),
                    "Error: tool call was interrupted before completion: " + lost.reason(), true);
            case ToolResult.Running ignored -> null;
        };
    }
}
