package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.standard.RecordedStream;
import ai.mindconnect.llm.model.standard.StandardLlmModelProviderId;
import ai.mindconnect.llm.model.standard.TestJson;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tokens of a Chat Completions stream, OpenAI's, Azure's and the compatible servers': the
 * totals already include the cached and the reasoning share, which the details objects tell
 * apart; a server that sends no details has no shares.
 */
class OpenAiChatModelUsageTest {

    private static final String DETAILED_ANSWER = """
            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":"Hello"},"finish_reason":null}]}

            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{},"finish_reason":"stop"}]}

            data: {"id":"chatcmpl-1","object":"chat.completion.chunk","choices":[],"usage":{"prompt_tokens":2000,"completion_tokens":500,"total_tokens":2500,"prompt_tokens_details":{"cached_tokens":1536,"audio_tokens":0},"completion_tokens_details":{"reasoning_tokens":384,"audio_tokens":0,"accepted_prediction_tokens":0,"rejected_prediction_tokens":0}}}

            data: [DONE]

            """;

    @Test
    void openai_reports_the_cached_and_the_reasoning_share_inside_its_totals() {
        OpenAiCompatibleChatModel chatModel = new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER,
                StandardLlmModelProviderId.OPENAI_CHAT_COMPLETIONS.id());

        RecordedStream played = RecordedStream.play(chatModel, "o4-mini", DETAILED_ANSWER);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 2000, 500, 1536, 384));
        assertThat(played.event().cachedPromptTokens()).isEqualTo(1536);
        assertThat(played.event().reasoningTokens()).isEqualTo(384);
    }

    @Test
    void azure_answers_in_the_same_shape() {
        RecordedStream played = RecordedStream.play(new AzureOpenAiChatModel(new OkHttpClient(), TestJson.MAPPER),
                "my-deployment", DETAILED_ANSWER);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 2000, 500, 1536, 384));
    }

    @Test
    void a_compatible_server_without_details_reports_its_totals_and_no_shares() {
        String answer = """
                data: {"id":"chatcmpl-1","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant","content":"Hello"},"finish_reason":"stop"}],"usage":{"prompt_tokens":31,"completion_tokens":7,"total_tokens":38}}

                data: [DONE]

                """;
        for (StandardLlmModelProviderId provider : new StandardLlmModelProviderId[]{
                StandardLlmModelProviderId.OLLAMA, StandardLlmModelProviderId.LM_STUDIO}) {
            OpenAiCompatibleChatModel chatModel = new OpenAiCompatibleChatModel(new OkHttpClient(), TestJson.MAPPER,
                    provider.id());

            RecordedStream played = RecordedStream.play(chatModel, "qwen3-8b", answer);

            assertThat(played.done()).as(provider.name())
                    .isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 31, 7, 0, 0));
        }
    }
}
