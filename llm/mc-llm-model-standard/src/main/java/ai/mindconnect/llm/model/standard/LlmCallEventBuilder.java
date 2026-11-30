package ai.mindconnect.llm.model.standard;

import ai.mindconnect.llm.model.api.domain.LlmCallEvent;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.api.domain.ToolCall;
import ai.mindconnect.llm.model.api.port.out.LlmCallListener;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Collects what one provider call tells its {@link LlmCallListener}: when it
 * started, the request as sent, every SSE block as it arrived, and at the
 * end the outcome. {@link #report} and {@link #reportFailure} hand the {@link LlmCallEvent} over inside
 * a try/catch, because a broken trace must never tear down the chat.
 */
public final class LlmCallEventBuilder {

    private static final Logger log = LoggerFactory.getLogger(LlmCallEventBuilder.class);

    private final Instant startedAt;
    private final long start;
    private final String model;
    private final List<String> responseEvents = new ArrayList<>();
    private String requestJson;
    private LlmCallEvent.ResponseSummary response;
    private LlmChatStreamChunk.Done outcome;

    /**
     * @param model the model's name at the provider, what the event carries; the config name
     *              stays empty, since only the gateway knows which config the call was routed by
     */
    public LlmCallEventBuilder(String model) {
        this.start = System.currentTimeMillis();
        this.startedAt = Instant.ofEpochMilli(start);
        this.model = model;
    }

    /**
     * The request as the trace carries it: pretty-printed, media payloads cut
     * out. A failure to serialise leaves the trace without its request; it
     * must not leave the call without its trace.
     */
    public void request(ObjectWriter prettyWriter, ObjectNode requestNode) {
        try {
            requestJson = prettyWriter.writeValueAsString(TraceRedaction.redactMedia(requestNode));
        } catch (Exception e) {
            // The wire request is built from the same node and fails on its own; the trace just goes without.
        }
    }

    /** The SSE blocks as they arrived; the chat model adds each one. */
    public List<String> responseEvents() {
        return responseEvents;
    }

    /** Milliseconds since the call started. */
    public long elapsedMillis() {
        return System.currentTimeMillis() - start;
    }

    /**
     * What the model answered: what it said, and in {@code outcome} why it stopped and the
     * tokens it used — the chunk the stream ends with, or would have ended with.
     */
    public void response(LlmCallEvent.ResponseSummary response, LlmChatStreamChunk.Done outcome) {
        this.response = response;
        this.outcome = outcome;
    }

    /** Hands the event of a call that went through to the listener; see {@link #reportFailure}. */
    public void report(LlmCallListener listener) {
        reportFailure(listener, null, null);
    }

    /**
     * Hands the event of a failed call to the listener, with what the
     * provider answered so far; a listener that throws is logged and otherwise ignored.
     */
    public void reportFailure(LlmCallListener listener, Integer errorStatus, String errorBody) {
        if (listener == null) return;
        try {
            listener.onCall(new LlmCallEvent(
                    startedAt, elapsedMillis(),
                    null, model,
                    outcome == null ? 0 : outcome.inputTokens(),
                    outcome == null ? 0 : outcome.outputTokens(),
                    outcome == null ? 0 : outcome.cachedInputTokens(),
                    outcome == null ? 0 : outcome.reasoningTokens(),
                    outcome == null ? null : outcome.finishReason().name(),
                    requestJson, responseEvents, response,
                    errorStatus, errorBody));
        } catch (Exception e) {
            log.warn("LlmCallListener threw — swallowing to keep chat alive: {}", e.getMessage());
        }
    }

    /** What the model said, or {@code null} when it said nothing and called nothing. */
    public static LlmCallEvent.ResponseSummary summary(CharSequence text, List<ToolCall> toolCalls) {
        String assistantText = text.length() == 0 ? null : text.toString();
        if (assistantText == null && toolCalls.isEmpty()) return null;
        return new LlmCallEvent.ResponseSummary(assistantText, toolCalls);
    }
}
