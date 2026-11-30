package ai.mindconnect.llm.model.standard.openai;

import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.standard.RecordedStream;
import ai.mindconnect.llm.model.standard.TestJson;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tokens of a Responses stream: {@code input_tokens} and {@code output_tokens} are the
 * totals, {@code input_tokens_details.cached_tokens} and
 * {@code output_tokens_details.reasoning_tokens} the shares inside them.
 */
class OpenAiResponsesChatModelUsageTest {

    @Test
    void the_cached_and_the_reasoning_share_are_kept_beside_the_totals() {
        String answer = """
                event: response.output_text.delta
                data: {"type":"response.output_text.delta","delta":"Hello","output_index":0}

                event: response.completed
                data: {"type":"response.completed","response":{"status":"completed","usage":{"input_tokens":3000,"input_tokens_details":{"cached_tokens":2048},"output_tokens":900,"output_tokens_details":{"reasoning_tokens":640},"total_tokens":3900},"incomplete_details":null}}

                """;

        RecordedStream played = RecordedStream.play(new OpenAiResponsesChatModel(new OkHttpClient(), TestJson.MAPPER),
                "gpt-4.1", answer);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 3000, 900, 2048, 640));
        assertThat(played.event().cachedPromptTokens()).isEqualTo(2048);
        assertThat(played.event().reasoningTokens()).isEqualTo(640);
    }
}
