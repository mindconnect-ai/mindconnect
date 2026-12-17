package ai.mindconnect.agent.api.service.llm;

import ai.mindconnect.llm.gateway.configtest.LlmConfigTestService;

/**
 * What {@code POST /api/llm-configs/{id}/test} answers: whether the config answered ({@code ok}), its reply with
 * token counts, or the {@code error} it failed with, and how long it took.
 */
public record LlmConfigTestResult(boolean ok, String text, String error, int inputTokens, int outputTokens,
                                  long durationMillis, String finishReason) {

    static LlmConfigTestResult of(LlmConfigTestService.Result result) {
        return new LlmConfigTestResult(result.ok(), result.text(), result.errorMessage(), result.inputTokens(),
                result.outputTokens(), result.durationMs(), result.finishReason());
    }
}
