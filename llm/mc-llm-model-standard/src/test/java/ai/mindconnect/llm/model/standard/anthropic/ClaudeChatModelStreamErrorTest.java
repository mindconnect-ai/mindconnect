package ai.mindconnect.llm.model.standard.anthropic;

import ai.mindconnect.llm.model.domain.LlmTransientException;
import ai.mindconnect.llm.model.standard.RecordedStream;
import ai.mindconnect.llm.model.standard.TestJson;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * An {@code error} event in the middle of a Messages stream, as Anthropic documents it: the
 * answer so far is not whole, so the call fails instead of ending as if complete.
 */
class ClaudeChatModelStreamErrorTest {

    private final ClaudeChatModel chatModel = new ClaudeChatModel(new OkHttpClient(), TestJson.MAPPER);

    private static String brokenOffWith(String error) {
        return """
                event: message_start
                data: {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-4-6","content":[],"stop_reason":null,"usage":{"input_tokens":12,"output_tokens":1}}}

                event: content_block_start
                data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

                event: content_block_delta
                data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Hel"}}

                event: error
                data: %s

                """.formatted(error);
    }

    @Test
    void an_overloaded_error_mid_stream_fails_the_call_as_an_overload() {
        assertThatThrownBy(() -> RecordedStream.play(chatModel, "claude-sonnet-4-6",
                brokenOffWith("{\"type\": \"error\", \"error\": {\"type\": \"overloaded_error\", \"message\": \"Overloaded\"}}")))
                .isInstanceOfSatisfying(LlmTransientException.class, e -> {
                    assertThat(e.status()).isEqualTo(529);
                    assertThat(e.getMessage()).contains("overloaded_error", "Overloaded");
                });
    }

    @Test
    void a_rate_limit_error_mid_stream_fails_the_call_as_a_rate_limit() {
        assertThatThrownBy(() -> RecordedStream.play(chatModel, "claude-sonnet-4-6",
                brokenOffWith("{\"type\": \"error\", \"error\": {\"type\": \"rate_limit_error\", \"message\": \"slow down\"}}")))
                .isInstanceOfSatisfying(LlmTransientException.class, e -> assertThat(e.status()).isEqualTo(429));
    }

    @Test
    void any_other_error_mid_stream_fails_the_call_as_an_error_of_the_provider() {
        assertThatThrownBy(() -> RecordedStream.play(chatModel, "claude-sonnet-4-6",
                brokenOffWith("{\"type\": \"error\", \"error\": {\"type\": \"api_error\", \"message\": \"Internal\"}}")))
                .isNotInstanceOf(LlmTransientException.class)
                .isInstanceOf(ai.mindconnect.llm.model.domain.LlmProviderException.class)
                .hasMessageContaining("api_error");
    }
}
