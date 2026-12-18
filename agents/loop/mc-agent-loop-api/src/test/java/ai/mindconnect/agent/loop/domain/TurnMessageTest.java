package ai.mindconnect.agent.loop.domain;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** A message's content as typed parts, and the text every non-media reader wants. */
class TurnMessageTest {

    private static TurnMessage user(ContentPart... parts) {
        return new TurnMessage(null, null, TurnMessage.Type.USER, List.of(parts), List.of(), Map.of());
    }

    @Test
    void the_text_joins_the_text_parts_and_skips_media() {
        TurnMessage message = user(
                new ContentPart.Text("compare these"),
                ContentPart.Image.of(new ContentPart.MediaSource.Url("https://example.org/a.png")),
                new ContentPart.Document(new ContentPart.MediaSource.FileId("file-1"), "report.pdf"),
                new ContentPart.Text("and tell me the difference"));

        assertThat(message.text()).isEqualTo("compare these\nand tell me the difference");
        assertThat(message.content()).hasSize(4);
    }

    @Test
    void a_message_that_is_only_media_has_empty_text() {
        TurnMessage message = user(new ContentPart.Audio(
                new ContentPart.MediaSource.Inline("UklGRg==", "audio/wav")));

        assertThat(message.text()).isEmpty();
    }

    @Test
    void an_assistant_answer_and_a_tool_result_are_one_text_part() {
        assertThat(TurnMessage.assistant("hello").content())
                .containsExactly(new ContentPart.Text("hello"));
        assertThat(TurnMessage.toolResult("c1", "search", "found it", false).content())
                .containsExactly(new ContentPart.Text("found it"));
    }

    @Test
    void a_dispatch_marker_and_a_tool_call_request_have_no_content() {
        assertThat(TurnMessage.dispatched("c1").content()).isEmpty();
        assertThat(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "search", Map.of()))).content())
                .isEmpty();
    }

    @Test
    void storing_and_extending_a_message_keep_its_parts() {
        ContentPart image = ContentPart.Image.of(new ContentPart.MediaSource.FileId("file-1"));
        TurnMessage stored = user(new ContentPart.Text("look"), image)
                .inTurn(TurnId.of("turn-1"))
                .stored("m1")
                .with("durationMs", 12L);

        assertThat(stored.id()).isEqualTo("m1");
        assertThat(stored.turnId()).isEqualTo(TurnId.of("turn-1"));
        assertThat(stored.content()).containsExactly(new ContentPart.Text("look"), image);
        assertThat(stored.metadata()).containsEntry("durationMs", 12L);
    }

    @Test
    void a_message_says_what_its_model_call_cost_and_others_say_nothing() {
        assertThat(TurnMessage.assistant("hello").withUsage(Usage.of(120, 15)).usage())
                .contains(Usage.of(120, 15));
        assertThat(TurnMessage.assistant("hello").usage()).isEmpty();
    }

    @Test
    void a_cost_read_back_from_a_json_store_is_still_a_cost() {
        // a store that keeps metadata as JSON hands back Integers for small longs
        TurnMessage reloaded = TurnMessage.assistant("hello").with("inputTokens", 120).with("outputTokens", 15);

        assertThat(reloaded.usage()).contains(Usage.of(120, 15));
    }

    @Test
    void the_cached_and_the_reasoning_share_travel_with_the_message_and_a_json_store_gives_them_back() {
        TurnMessage counted = TurnMessage.assistant("hello").withUsage(new Usage(1200, 300, 1000, 250));
        TurnMessage reloaded = TurnMessage.assistant("hello").with("inputTokens", 1200).with("outputTokens", 300)
                .with("cachedInputTokens", 1000).with("reasoningTokens", 250);

        assertThat(counted.usage()).contains(new Usage(1200, 300, 1000, 250));
        assertThat(reloaded.usage()).contains(new Usage(1200, 300, 1000, 250));
    }

    @Test
    void a_message_without_shares_keeps_its_old_keys_and_one_stored_before_reads_them_as_zero() {
        TurnMessage counted = TurnMessage.assistant("hello").withUsage(Usage.of(120, 15));
        TurnMessage storedBefore = TurnMessage.assistant("hello").with("inputTokens", 120).with("outputTokens", 15);

        assertThat(counted.metadata()).doesNotContainKeys("cachedInputTokens", "reasoningTokens");
        assertThat(storedBefore.usage()).contains(new Usage(120, 15, 0, 0));
    }

    @Test
    void a_message_names_the_model_that_answered_and_one_written_before_names_none() {
        TurnMessage named = TurnMessage.assistant("hello").withModel("fast", "gpt-5-mini");

        assertThat(named.llmConfigName()).contains("fast");
        assertThat(named.modelName()).contains("gpt-5-mini");
        assertThat(TurnMessage.assistant("hello").llmConfigName()).isEmpty();
        assertThat(TurnMessage.assistant("hello").withModel("fast", null).modelName()).isEmpty();
    }

    @Test
    void a_new_text_keeps_id_turn_metadata_and_media_and_stands_where_the_first_text_stood() {
        ContentPart image = ContentPart.Image.of(new ContentPart.MediaSource.Url("https://example.org/a.png"));
        TurnMessage said = new TurnMessage("m1", TurnId.of("t1"), TurnMessage.Type.USER,
                List.of(image, new ContentPart.Text("first"), new ContentPart.Text("second")), List.of(),
                Map.of("source", "mail"));

        TurnMessage changed = said.withText("rewritten");

        assertThat(changed.content()).containsExactly(image, new ContentPart.Text("rewritten"));
        assertThat(changed.id()).isEqualTo("m1");
        assertThat(changed.turnId()).isEqualTo(TurnId.of("t1"));
        assertThat(changed.metadata()).isEqualTo(Map.of("source", "mail"));
        assertThat(user(image).withText("caption").content()).containsExactly(image, new ContentPart.Text("caption"));
    }

    @Test
    void a_prompt_changes_only_its_last_user_message() {
        LlmPrompt prompt = new LlmPrompt(ModelSettings.NONE, "You help.", List.of(), null, List.of(
                TurnMessage.user("first"), TurnMessage.assistant("answer"), TurnMessage.user("second"),
                TurnMessage.toolResult("c1", "lookup", "found", false)));

        LlmPrompt changed = prompt.withLastUserMessage(message -> message.withText(message.text() + " In German."));

        assertThat(changed.history()).extracting(TurnMessage::text)
                .containsExactly("first", "answer", "second In German.", "found");
        assertThat(changed.instructions()).isEqualTo("You help.");
    }

    @Test
    void a_tool_result_names_its_call_its_tool_and_whether_it_failed() {
        TurnMessage failed = TurnMessage.toolResult("c1", "bash", "no such file", true);
        TurnMessage dispatched = TurnMessage.dispatched("c2");

        assertThat(failed.callId()).contains("c1");
        assertThat(failed.toolName()).contains("bash");
        assertThat(failed.failed()).isTrue();
        assertThat(dispatched.callId()).contains("c2");
        assertThat(dispatched.toolName()).isEmpty();
        assertThat(dispatched.failed()).isFalse();
        assertThat(TurnMessage.assistant("Hi").callId()).isEmpty();
    }
}
