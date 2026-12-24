package ai.mindconnect.agent.api.service.trace;

import java.time.Instant;
import java.util.List;

import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTrace;
import ai.mindconnect.agent.plugin.llmtrace.domain.LlmCallTraceHeader;
import ai.mindconnect.agent.plugin.llmtrace.domain.TraceContext;
import ai.mindconnect.llm.management.domain.LlmCost;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One call to a model, as it was traced: who made it ({@code sessionId}, {@code turnId}, {@code agentName}; a
 * sub-agent's call has a {@code parentTurnId} and a {@code depth} above 0), what it used and how it ended. A list
 * answers the calls without their bodies, each with what it {@code cost} at the stored prices, absent for a call
 * that names no model or used no tokens; one call also has the {@code requestJson} sent, the
 * {@code responseEvents} received and the {@code errorBody} of a call that failed.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TraceView(String id, String sessionId, String turnId, String parentTurnId, Integer depth,
                        String agentName, Instant startedAt, long durationMillis, String llmConfigName,
                        String modelName, int promptTokens, int completionTokens, int cachedPromptTokens,
                        int reasoningTokens, String finishReason, Integer errorStatus, LlmCost cost,
                        String requestJson,
                        List<String> responseEvents, String errorBody) {

    static TraceView header(LlmCallTraceHeader call, LlmCost cost) {
        return of(call, cost, null, null, null);
    }

    static TraceView of(LlmCallTrace call) {
        return of(call, null, call.requestJson(), call.responseEvents(), call.errorBody());
    }

    private static TraceView of(LlmCallTraceHeader call, LlmCost cost, String requestJson, List<String> responseEvents,
                                String errorBody) {
        TraceContext context = call.context();
        return new TraceView(call.id() == null ? null : call.id().value(),
                context == null || context.sessionId() == null ? null : context.sessionId().value(),
                context == null || context.turnId() == null ? null : context.turnId().value(),
                context == null || context.parentTurnId() == null ? null : context.parentTurnId().value(),
                context == null ? null : context.depth(), context == null ? null : context.agentName(),
                call.startedAt(), call.durationMs(), call.llmConfigName(), call.modelName(), call.promptTokens(),
                call.completionTokens(), call.cachedPromptTokens(), call.reasoningTokens(), call.finishReason(),
                call.errorStatus(), cost, requestJson, responseEvents, errorBody);
    }
}
