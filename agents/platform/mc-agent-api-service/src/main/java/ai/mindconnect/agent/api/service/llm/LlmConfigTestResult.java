package ai.mindconnect.agent.api.service.llm;

import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What {@code POST /api/llm-configs/{id}/test} answers: whether the config answered ({@code ok}), its reply with
 * token counts, or the {@code error} it failed with, and how long it took; {@code finishReason} as the model
 * ended ({@code stop}, {@code tool_calls}, {@code length}) or what a non-chat config returned, absent when there is
 * none.
 */
public record LlmConfigTestResult(boolean ok, String text, String error, int inputTokens, int outputTokens,
                                  long durationMillis,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) String finishReason) {

    static LlmConfigTestResult of(LlmConfigTestService.Result result) {
        return new LlmConfigTestResult(result.ok(), result.text(), result.errorMessage(), result.inputTokens(),
                result.outputTokens(), result.durationMs(),
                result.finishReason() == null || result.finishReason().isEmpty() ? null : result.finishReason());
    }
}
