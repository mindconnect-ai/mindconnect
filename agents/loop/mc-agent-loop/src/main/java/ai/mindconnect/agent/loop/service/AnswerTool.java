package ai.mindconnect.agent.loop.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.RoundOutcome;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.schema.SchemaValidator;

/**
 * The {@link TurnHistory#ANSWER_TOOL} of a turn asked for a structured answer: what the model is offered
 * and told, and what a round of it comes to. A call that fits the schema ends the turn with its arguments
 * as the answer, written as JSON text; one that does not is answered with what is wrong, as a tool's error
 * would be; an answer in plain text is followed by one reminder within the turn. The round itself writes
 * these results: the call runs nowhere, so it needs no executor and no approval.
 */
final class AnswerTool {

    /** Metadata key on the user message the round writes to remind the model of the answer tool. */
    private static final String REMINDER = "answerReminder";

    private final Map<String, Object> schema;

    private AnswerTool(Map<String, Object> schema) {
        this.schema = schema;
    }

    /** The answer tool of the turn; empty for a turn that was asked for no structured answer. */
    static Optional<AnswerTool> of(List<TurnMessage> turn) {
        return TurnHistory.answerSchema(turn).map(AnswerTool::new);
    }

    ToolDefinition definition() {
        return new ToolDefinition(TurnHistory.ANSWER_TOOL, "Gives the final answer to the user's request, in the "
                + "form the parameters describe. Call it once, at the end, when you have the answer.", schema);
    }

    String instructions(String instructions) {
        String rule = "When you have the answer, give it by calling the " + TurnHistory.ANSWER_TOOL
                + " tool with the whole answer as its arguments, instead of answering in text.";
        return instructions.isBlank() ? rule : instructions + "\n\n" + rule;
    }

    /** What the round that got {@code answer} comes to, which the plain reading of it says was {@code plain}. */
    RoundOutcome roundOutcome(LlmAnswer answer, RoundOutcome.Outcome plain, List<TurnMessage> turn) {
        List<ToolCall> calls = answer.messages().stream()
                .filter(message -> message.type() == TurnMessage.Type.TOOL_CALL)
                .flatMap(message -> message.toolCalls().stream()).toList();
        boolean answerCalled = calls.stream().anyMatch(call -> call.toolName().equals(TurnHistory.ANSWER_TOOL));
        if (plain == RoundOutcome.Outcome.CALLS_REQUESTED && answerCalled) {
            return judged(answer, calls);
        }
        if (plain == RoundOutcome.Outcome.ANSWERED && saysSomething(answer) && !reminded(turn)) {
            List<TurnMessage> added = new ArrayList<>(answer.messages());
            added.add(TurnMessage.user("Give your answer by calling the " + TurnHistory.ANSWER_TOOL
                    + " tool, with the whole answer as its arguments.").with(REMINDER, true));
            return new RoundOutcome(added, RoundOutcome.Outcome.CALLS_REQUESTED, answer.usage(), List.of());
        }
        return new RoundOutcome(answer.messages(), plain, answer.usage(), List.of());
    }

    /**
     * The first answer call that fits ends the turn, and every other call of the answer is closed unrun; when
     * none fits, each answer call gets its errors and the other calls run as asked.
     */
    private RoundOutcome judged(LlmAnswer answer, List<ToolCall> calls) {
        Schema form = Schema.fromMap(schema);
        Optional<ToolCall> fitting = calls.stream()
                .filter(call -> call.toolName().equals(TurnHistory.ANSWER_TOOL))
                .filter(call -> SchemaValidator.isValid(form, call.arguments()))
                .findFirst();
        List<TurnMessage> added = new ArrayList<>(answer.messages());
        if (fitting.isPresent()) {
            for (ToolCall call : calls) {
                added.add(call == fitting.get()
                        ? TurnMessage.toolResult(call.callId(), call.toolName(), "Answer received.", false)
                        : TurnMessage.toolResult(call.callId(), call.toolName(),
                                "Error: not executed — the turn ended with its answer.", true));
            }
            added.add(TurnMessage.assistant(JsonText.of(fitting.get().arguments()))
                    .with(TurnHistory.STRUCTURED_ANSWER, fitting.get().arguments()));
            return new RoundOutcome(added, RoundOutcome.Outcome.ANSWERED, answer.usage(), List.of());
        }
        calls.stream().filter(call -> call.toolName().equals(TurnHistory.ANSWER_TOOL)).forEach(call ->
                added.add(TurnMessage.toolResult(call.callId(), call.toolName(), "Error: the answer does not fit "
                        + "its schema: " + String.join("; ", SchemaValidator.validate(form, call.arguments()))
                        + ". Call " + TurnHistory.ANSWER_TOOL + " again with the whole corrected answer.", true)));
        return new RoundOutcome(added, RoundOutcome.Outcome.CALLS_REQUESTED, answer.usage(), List.of());
    }

    private static boolean saysSomething(LlmAnswer answer) {
        return answer.messages().stream().anyMatch(message -> message.type() == TurnMessage.Type.ASSISTANT);
    }

    private static boolean reminded(List<TurnMessage> turn) {
        return turn.stream().anyMatch(message -> Boolean.TRUE.equals(message.metadata().get(REMINDER)));
    }
}
