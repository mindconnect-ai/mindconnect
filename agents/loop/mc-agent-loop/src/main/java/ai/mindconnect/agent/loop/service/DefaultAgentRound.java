package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolCallState;
import ai.mindconnect.agent.loop.domain.ToolChoice;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.in.AgentRound;
import ai.mindconnect.agent.loop.port.in.TurnContext;
import ai.mindconnect.agent.loop.port.out.AgentRoundToolExecutor;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.loop.port.out.ToolCallListener;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;

/**
 * {@link AgentRound} over the two ports a round needs: either it asks the
 * {@link ModelGateway}, or it advances the open tool calls through the
 * {@link AgentRoundToolExecutor}. Never both — that keeps every round a step
 * the caller can persist, stream and resume.
 *
 * <pre>
 * 1. Open tool calls?  → hand on those just made or answered, close the lost ones
 * 2. None open?        → ask the model
 * </pre>
 *
 * <p>What becomes of a call the round does not hear: whoever runs it keeps the question it asks
 * and its result among the turn's messages ({@link ToolCallListener}), and the round reads how
 * each open call stands from them ({@link TurnHistory#stateOf}). The one result a round writes
 * itself is that of a call whose execution is gone ({@link AgentRoundToolExecutor#lost}).
 *
 * <p>The instructions and the tools the {@link ToolResolver} offers are put
 * together anew for every call; a turn asked for a structured answer is
 * offered its answer tool beside them ({@link AnswerTool}).
 *
 * <p>A cancel reaches only what is in flight, so a round reads the turn's cancel state before it
 * starts anything — the model call, each tool — and hands it to the {@link ModelGateway}, which reads
 * it again once a cancel can reach its call.
 */
public final class DefaultAgentRound implements AgentRound {

    /** What a model call that may call no tool is told, after the agent's own instructions. */
    private static final String NO_MORE_TOOLS = "You can call no more tools in this turn. Answer now with what you "
            + "have found so far, and say what remains open.";

    private final ModelGateway llm;
    private final AgentRoundToolExecutor agentRoundToolExecutor;
    private final Supplier<String> instructions;
    private final ToolResolver toolResolver;
    private final ModelSettings modelSettings;
    private final UnaryOperator<String> toolNameOf;

    /**
     * @param instructions asked for every model call, so they may be rendered
     *                     from a template with what holds at that moment
     * @param toolResolver what the model is offered; running the calls is the
     *                     executor's
     * @param modelSettings the agent's model settings, handed to the model with
     *                      every call
     * @param toolNameOf   the tool each name on offer stands for: every call the model asks for carries
     *                     it from then on, in the history and on its way to the tool
     */
    public DefaultAgentRound(ModelGateway llm, AgentRoundToolExecutor agentRoundToolExecutor,
                             Supplier<String> instructions, ToolResolver toolResolver, ModelSettings modelSettings,
                             UnaryOperator<String> toolNameOf) {
        this.llm = llm;
        this.agentRoundToolExecutor = agentRoundToolExecutor;
        this.instructions = instructions;
        this.toolResolver = toolResolver;
        this.modelSettings = modelSettings;
        this.toolNameOf = toolNameOf;
    }

    @Override
    public RoundOutcome execute(TurnContext turn, List<TurnMessage> history, ToolChoice toolChoice,
                                BooleanSupplier cancelRequested) {
        List<TurnMessage> written = TurnHistory.currentTurn(history);
        return TurnHistory.allToolCallDone(written)
                ? askModel(turn.turnId(), turn.sessionId(), history, turn.turnEventListener(), toolChoice, cancelRequested)
                : advanceCalls(turn, written, cancelRequested);
    }

    @Override
    public void cancel(TurnId turnId) {
        llm.cancel(turnId);
        agentRoundToolExecutor.cancel(turnId);
    }

    private RoundOutcome askModel(TurnId turnId, SessionId sessionId, List<TurnMessage> history,
                                  TurnEventListener turnEventListener, ToolChoice toolChoice,
                                  BooleanSupplier cancelRequested) {
        if (cancelRequested.getAsBoolean()) {
            // As a call cut off before its first token: the model is not asked and nothing was said.
            return new RoundOutcome(List.of(), RoundOutcome.Outcome.TRUNCATED, Usage.ZERO, List.of());
        }
        turnEventListener.onEvent(new TurnStreamEvent.AskingLlm());
        List<TurnMessage> turn = TurnHistory.currentTurn(history);
        // A call that may call no tool cannot call the answer tool either: its text is the answer.
        Optional<AnswerTool> answerTool = toolChoice.type() == ToolChoice.Type.NONE ? Optional.empty() : AnswerTool.of(turn);
        LlmAnswer answer = withTools(llm.ask(new ModelRequest(turnId, sessionId,
                prompt(history, answerTool, toolChoice), turnEventListener, cancelRequested)));
        RoundOutcome.Outcome outcome = outcomeOf(answer);
        return answerTool.map(tool -> tool.roundOutcome(answer, outcome, turn))
                .orElseGet(() -> new RoundOutcome(answer.messages(), outcome, answer.usage(), List.of()));
    }

    /** The answer with each call it asks for taken against the offer: standing for the tool its name was offered for. */
    private LlmAnswer withTools(LlmAnswer answer) {
        return answer.withMessages(answer.messages().stream().map(message -> message.toolCalls().isEmpty() ? message
                : message.withToolCalls(message.toolCalls().stream()
                        .map(call -> call.withTool(toolNameOf.apply(call.toolName()))).toList())).toList());
    }

    private LlmPrompt prompt(List<TurnMessage> history, Optional<AnswerTool> answerTool, ToolChoice toolChoice) {
        String rendered = instructions.get();
        String text = rendered == null ? "" : rendered;
        if (toolChoice.type() == ToolChoice.Type.NONE) {
            // Told as well as forbidden: a model barred from tools without being told may answer nothing.
            text = (text.isBlank() ? "" : text + "\n\n") + NO_MORE_TOOLS;
        }
        LlmPrompt prompt = new LlmPrompt(modelSettings, text, toolResolver.toolDefinitions(), toolChoice, history);
        return answerTool.map(tool -> prompt.withInstructions(tool.instructions(prompt.instructions()))
                .withTools(Stream.concat(prompt.tools().stream(), Stream.of(tool.definition())).toList())).orElse(prompt);
    }

    private static RoundOutcome.Outcome outcomeOf(LlmAnswer answer) {
        if (answer.truncated()) return RoundOutcome.Outcome.TRUNCATED;
        boolean callsRequested = answer.messages().stream()
                .anyMatch(m -> m.type() == TurnMessage.Type.TOOL_CALL);
        return callsRequested ? RoundOutcome.Outcome.CALLS_REQUESTED : RoundOutcome.Outcome.ANSWERED;
    }

    /**
     * @param turn    the turn, whose journal takes the markers and what the calls tell
     * @param written the turn's messages as they stood when the round began
     */
    private RoundOutcome advanceCalls(TurnContext turn, List<TurnMessage> written, BooleanSupplier cancelRequested) {
        ToolCallListener listener = new JournalToolCallListener(turn.journal());
        List<String> waitingFor = new ArrayList<>();
        boolean advanced = false;

        for (ToolCall call : TurnHistory.openToolCalls(written)) {
            switch (TurnHistory.stateOf(written, call)) {
                case ToolCallState.Over over -> { }
                case ToolCallState.Waits waits -> waitingFor.add(call.callId());
                case ToolCallState.GoesOn state -> {
                    if (TurnHistory.handedOn(written, call.callId())) {
                        // With the executor, and no word of it since: under way there, or gone.
                        Optional<String> lost = agentRoundToolExecutor.lost(call.callId());
                        if (lost.isEmpty()) {
                            waitingFor.add(call.callId());
                        } else {
                            turn.journal().append(List.of(TurnMessage.toolResult(call.callId(), call.toolName(),
                                    "Error: tool call was interrupted before completion: " + lost.get(), true)
                                    .inTurn(turn.turnId())));
                            advanced = true;
                        }
                    } else if (!cancelRequested.getAsBoolean()) {       // told to stop: what is not started yet stays unstarted
                        // Just made, or answered: the marker is kept before the executor is asked.
                        turn.journal().append(List.of(TurnMessage.dispatched(call.callId()).inTurn(turn.turnId())));
                        agentRoundToolExecutor.execute(turn.turnId(), turn.sessionId(), call, state, listener);
                        advanced = true;
                    }
                }
            }
        }
        RoundOutcome.Outcome outcome = advanced
                ? RoundOutcome.Outcome.TOOLS_ADVANCED
                : RoundOutcome.Outcome.WAITING;
        return new RoundOutcome(List.of(), outcome, Usage.ZERO, waitingFor);
    }
}
