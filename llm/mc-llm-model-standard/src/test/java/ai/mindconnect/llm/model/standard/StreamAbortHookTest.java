package ai.mindconnect.llm.model.standard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.llm.model.domain.Cancellation;
import ai.mindconnect.llm.model.standard.anthropic.ClaudeChatModel;
import ai.mindconnect.llm.model.standard.openai.OpenAiResponsesChatModel;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;

/**
 * A streaming call lets go of its abort hook once it has ended: a cancellation that outlives the
 * call — one for a whole turn — keeps no hook per call, and a cancel later touches no ended call.
 */
class StreamAbortHookTest {

    private static final String CLAUDE_ANSWER = """
            event: message_start
            data: {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-4-6","content":[],"stop_reason":null,"usage":{"input_tokens":12,"output_tokens":1}}}

            event: message_delta
            data: {"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":2}}

            event: message_stop
            data: {"type":"message_stop"}

            """;

    private static final String RESPONSES_ANSWER = """
            event: response.completed
            data: {"type":"response.completed","response":{"status":"completed","usage":{"input_tokens":3,"output_tokens":2,"total_tokens":5},"incomplete_details":null}}

            """;

    private final List<Call> cancelled = new CopyOnWriteArrayList<>();
    private final OkHttpClient httpClient = new OkHttpClient.Builder().eventListener(new EventListener() {
        @Override
        public void canceled(Call call) {
            cancelled.add(call);
        }
    }).build();

    @Test
    void an_sse_stream_that_ended_is_not_aborted_by_a_later_cancel() {
        Cancellation cancellation = new Cancellation();
        RecordedStream.play(new ClaudeChatModel(httpClient, TestJson.MAPPER), "claude-sonnet-4-6", CLAUDE_ANSWER,
                cancellation);

        cancellation.cancel();

        assertThat(cancelled).isEmpty();
    }

    @Test
    void a_responses_stream_that_ended_is_not_aborted_by_a_later_cancel() {
        Cancellation cancellation = new Cancellation();
        RecordedStream.play(new OpenAiResponsesChatModel(httpClient, TestJson.MAPPER), "gpt-4.1", RESPONSES_ANSWER,
                cancellation);

        cancellation.cancel();

        assertThat(cancelled).isEmpty();
    }
}
