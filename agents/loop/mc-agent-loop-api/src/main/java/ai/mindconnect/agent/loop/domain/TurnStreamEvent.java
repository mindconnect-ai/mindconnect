package ai.mindconnect.agent.loop.domain;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the loop reports of a turn: what passes between the model and the
 * tools. The names are those a client reads on its stream.
 *
 * <p>Two kinds travel on the same channel. What the loop reports is durable:
 * a {@link MessageWritten} is announced after the message is stored, so a
 * watcher never sees something a reload would not show, and the tool calls
 * and results it holds are announced just before it. What the model call
 * reports is not: {@link TextDelta} and {@link Thinking} are fragments of an
 * answer still being written, and the message that finally holds them
 * follows as a {@link MessageWritten}.
 *
 * <p>How a turn left is what the loop returns, not an event: a caller that
 * keeps turns knows more about their end than the loop does.
 *
 * <p>The family: the records here and the two {@link TurnInterruptionEvent}s. It may grow
 * in a minor release: a new kind may join this family. A {@code switch} over it outside this
 * SDK should have a {@code default} branch, so code compiled against this version keeps working.
 */
public sealed interface TurnStreamEvent extends StreamEvent
        permits TurnStreamEvent.AskingLlm, TurnStreamEvent.TextDelta, TurnStreamEvent.Thinking,
                TurnStreamEvent.ToolCallStarted, TurnStreamEvent.ToolCallResult, TurnStreamEvent.ToolCallFailed,
                TurnStreamEvent.MessageWritten, TurnStreamEvent.TurnUsage, TurnInterruptionEvent {

    /**
     * The tool calls a message asks for, or the result it brings, each as an event of its own — told
     * just before the message itself by whoever wrote it; none for any other message.
     */
    static List<TurnStreamEvent> toolEventsOf(TurnMessage message) {
        List<TurnStreamEvent> events = new ArrayList<>();
        if (message.type() == TurnMessage.Type.TOOL_CALL) {
            message.toolCalls().forEach(call ->
                    events.add(new ToolCallStarted(call.callId(), call.toolName(), call.arguments())));
        } else if (message.type() == TurnMessage.Type.TOOL_RESULT) {
            String callId = message.callId().orElse("");
            String toolName = message.toolName().orElse("tool");
            events.add(message.failed()
                    ? new ToolCallFailed(callId, toolName, message.text(), message.duration())
                    : new ToolCallResult(callId, toolName, message.text(), message.duration()));
        }
        return events;
    }

    /** The model is asked: told just before every call of the model, and for no other reason. */
    record AskingLlm() implements TurnStreamEvent {
        @Override public String kind() {
            return "asking_llm";
        }

        @Override public Map<String, Object> toDetails() {
            return Map.of();
        }
    }

    /** A fragment of the answer text the model is writing. */
    record TextDelta(String text) implements TurnStreamEvent {
        @Override public String kind() {
            return "text_delta";
        }

        @Override public Map<String, Object> toDetails() {
            return Map.of("text", text);
        }
    }

    /** A fragment of the model's readable reasoning; for showing, never fed back to the model. */
    record Thinking(String text) implements TurnStreamEvent {
        @Override public String kind() {
            return "thinking";
        }

        @Override public Map<String, Object> toDetails() {
            return Map.of("text", text);
        }
    }

    /**
     * A tool call the model asked for. A request may ask for several calls at once: each is told, in
     * the order of the request, and ends with a {@link ToolCallResult} or a {@link ToolCallFailed}
     * of the same {@code callId}.
     */
    record ToolCallStarted(String callId, String toolName, Map<String, Object> arguments)
            implements TurnStreamEvent {
        @Override public String kind() {
            return "tool_call_started";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("callId", callId, "toolName", toolName, "arguments", arguments);
        }
    }

    /**
     * A tool call ended with a result.
     *
     * @param duration how long the call ran ({@link TurnMessage#duration()}); empty where nobody measured it
     */
    record ToolCallResult(String callId, String toolName, String result, Optional<Duration> duration)
            implements TurnStreamEvent {
        @Override public String kind() {
            return "tool_call_result";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("callId", callId, "toolName", toolName, "result", result,
                    "durationMs", duration.map(Duration::toMillis).orElse(null));
        }
    }

    /**
     * A tool call went wrong; the model was told {@code error} and decides.
     *
     * @param duration as with a {@link ToolCallResult}; empty also for a call that never ran
     */
    record ToolCallFailed(String callId, String toolName, String error, Optional<Duration> duration)
            implements TurnStreamEvent {
        @Override public String kind() {
            return "tool_call_failed";
        }

        @Override public Map<String, Object> toDetails() {
            return StreamEvent.detailsOf("callId", callId, "toolName", toolName, "error", error,
                    "durationMs", duration.map(Duration::toMillis).orElse(null));
        }
    }

    /**
     * A message is in the conversation now — the stored one, with its id. A message told again
     * under the same id replaces the one told before: the question of a call
     * ({@link TurnMessage.Type#INTERRUPTION}) is told when it is asked and again, with its answer
     * on it, when it is answered.
     */
    record MessageWritten(TurnMessage message) implements TurnStreamEvent {
        @Override public String kind() {
            return "message";
        }

        @Override public Map<String, Object> toDetails() {
            return Map.of("message", new TurnMessageConverter().toJson(message));
        }
    }

    /**
     * What the turn has cost, as the providers reported it; told when the turn leaves for good.
     * The cached and the reasoning share lie inside the totals, as in {@link Usage}, and are in
     * the details only where not zero.
     */
    record TurnUsage(long inputTokens, long outputTokens, long cachedInputTokens, long reasoningTokens)
            implements TurnStreamEvent {

        public static TurnUsage of(Usage usage) {
            return new TurnUsage(usage.inputTokens(), usage.outputTokens(), usage.cachedInputTokens(),
                    usage.reasoningTokens());
        }

        @Override public String kind() {
            return "turn_usage";
        }

        @Override public Map<String, Object> toDetails() {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("inputTokens", inputTokens);
            details.put("outputTokens", outputTokens);
            if (cachedInputTokens != 0) details.put("cachedInputTokens", cachedInputTokens);
            if (reasoningTokens != 0) details.put("reasoningTokens", reasoningTokens);
            return details;
        }
    }
}
