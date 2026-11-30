package ai.mindconnect.llm.model.standard.gemini;

import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.standard.RecordedStream;
import ai.mindconnect.llm.model.standard.TestJson;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tokens of a {@code streamGenerateContent} stream as Gemini documents them in
 * {@code usageMetadata}: {@code promptTokenCount} includes the cached content,
 * {@code candidatesTokenCount} leaves out the thinking, which is billed as output.
 */
class GeminiChatModelUsageTest {

    private final GeminiChatModel chatModel = new GeminiChatModel(new OkHttpClient(), TestJson.MAPPER);

    @Test
    void thoughts_count_as_output_and_the_cached_and_thinking_shares_are_kept() {
        String answer = """
                data: {"candidates":[{"content":{"parts":[{"text":"Hel"}],"role":"model"}}],"usageMetadata":{"promptTokenCount":5000,"cachedContentTokenCount":4096,"totalTokenCount":5000},"modelVersion":"gemini-2.5-flash"}

                data: {"candidates":[{"content":{"parts":[{"text":"lo"}],"role":"model"},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":5000,"cachedContentTokenCount":4096,"candidatesTokenCount":20,"thoughtsTokenCount":300,"totalTokenCount":5320},"modelVersion":"gemini-2.5-flash"}

                """;

        RecordedStream played = RecordedStream.play(chatModel, "gemini-2.5-flash", answer);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 5000, 320, 4096, 300));
        assertThat(played.event().completionTokens()).isEqualTo(320);
        assertThat(played.event().reasoningTokens()).isEqualTo(300);
    }

    @Test
    void a_model_that_does_not_think_counts_its_candidates_alone() {
        String answer = """
                data: {"candidates":[{"content":{"parts":[{"text":"Hello"}],"role":"model"},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":8,"candidatesTokenCount":2,"totalTokenCount":10}}

                """;

        RecordedStream played = RecordedStream.play(chatModel, "gemini-2.0-flash", answer);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 8, 2, 0, 0));
    }
}
