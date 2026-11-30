package ai.mindconnect.llm.model.standard.anthropic;

import ai.mindconnect.llm.model.api.domain.FinishReason;
import ai.mindconnect.llm.model.api.domain.LlmChatStreamChunk;
import ai.mindconnect.llm.model.standard.RecordedStream;
import ai.mindconnect.llm.model.standard.TestJson;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The tokens of a Messages stream as Anthropic documents them: {@code input_tokens} is only
 * the input after the last cache breakpoint, the cache read and the cache write are billed as
 * input too, and {@code message_delta} carries the cumulative output.
 */
class ClaudeChatModelUsageTest {

    private final ClaudeChatModel chatModel = new ClaudeChatModel(new OkHttpClient(), TestJson.MAPPER);

    private static final String CACHED_ANSWER = """
            event: message_start
            data: {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-4-6","content":[],"stop_reason":null,"usage":{"input_tokens":12,"cache_creation_input_tokens":1500,"cache_read_input_tokens":20000,"output_tokens":1}}}

            event: content_block_start
            data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

            event: content_block_delta
            data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hello"}}

            event: content_block_stop
            data: {"type":"content_block_stop","index":0}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":42}}

            event: message_stop
            data: {"type":"message_stop"}

            """;

    @Test
    void cache_reads_and_cache_writes_count_as_input_and_the_read_is_kept_as_the_cached_share() {
        RecordedStream played = RecordedStream.play(chatModel, "claude-sonnet-4-6", CACHED_ANSWER);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 21512, 42, 20000, 0));
        assertThat(played.event().promptTokens()).isEqualTo(21512);
        assertThat(played.event().completionTokens()).isEqualTo(42);
        assertThat(played.event().cachedPromptTokens()).isEqualTo(20000);
    }

    @Test
    void cumulative_counts_in_the_message_delta_replace_those_of_the_start() {
        String answer = CACHED_ANSWER.replace("\"usage\":{\"output_tokens\":42}",
                "\"usage\":{\"input_tokens\":12,\"cache_creation_input_tokens\":1500,"
                        + "\"cache_read_input_tokens\":20000,\"output_tokens\":42}");

        RecordedStream played = RecordedStream.play(chatModel, "claude-sonnet-4-6", answer);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 21512, 42, 20000, 0));
    }

    @Test
    void a_call_without_caching_counts_its_input_tokens_alone() {
        String answer = CACHED_ANSWER.replace(",\"cache_creation_input_tokens\":1500,\"cache_read_input_tokens\":20000", "");

        RecordedStream played = RecordedStream.play(chatModel, "claude-sonnet-4-6", answer);

        assertThat(played.done()).isEqualTo(new LlmChatStreamChunk.Done(FinishReason.STOP, 12, 42, 0, 0));
    }
}
