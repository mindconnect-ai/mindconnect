package ai.mindconnect.agent.trace.domain;

import ai.mindconnect.llm.model.domain.LlmCallEvent;

import java.time.Instant;
import java.util.List;

/**
 * One provider call of a turn: the gateway's {@link LlmCallEvent} (verbatim
 * wire bodies, tokens, finish reason) with the {@link TraceContext} of the
 * session and turn it belongs to.
 */
public record LlmCallTrace(
        /** Stable id for this trace; carries the tenant, taken from the session it was recorded in. */
        TraceId id,
        TraceContext context,
        Instant startedAt,
        long durationMs,
        String llmConfigName,
        String modelName,
        int promptTokens,
        int completionTokens,
        /** The part of {@code promptTokens} read from the provider's cache. */
        int cachedPromptTokens,
        /** The part of {@code completionTokens} spent thinking. */
        int reasoningTokens,
        String finishReason,
        /** Verbatim provider wire request body (pretty-printed JSON). */
        String requestJson,
        /**
         * Verbatim SSE event blocks the provider streamed back, in arrival
         * order. One element per blank-line-separated event block.
         */
        List<String> responseEvents,
        /**
         * Reconstructed final assistant message — text + tool calls — for
         * a quick human reading. Built by the gateway adapter from the
         * stream deltas. {@code null} if the call failed.
         */
        LlmCallEvent.ResponseSummary response,
        /** HTTP status if the call failed, else null. */
        Integer errorStatus,
        /** Error body (provider JSON or exception message) if the call failed, else null. */
        String errorBody
) implements ai.mindconnect.agent.trace.domain.LlmCallTraceHeader {

    public static LlmCallTrace of(TraceContext context, LlmCallEvent event) {
        return new LlmCallTrace(
                TraceId.random(),
                context,
                event.startedAt(),
                event.durationMs(),
                event.llmConfigName(),
                event.modelName(),
                event.promptTokens(),
                event.completionTokens(),
                event.cachedPromptTokens(),
                event.reasoningTokens(),
                event.finishReason(),
                event.requestJson(),
                event.responseEvents(),
                event.response(),
                event.errorStatus(),
                event.errorBody());
    }
}
