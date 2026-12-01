package ai.mindconnect.chatui.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * A call whose approval was refused — by the user, or automatically because the same call was asked
 * again in the turn — never ran: its card says so instead of showing a failure that took "0 ms".
 */
class RefusedToolCardTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String REFUSED = InterruptionAnswer.reject("call_1", "not today").refusal();

    @Test
    void the_live_card_of_a_refused_call_says_it_was_not_approved() throws Exception {
        String card = JSON.writeValueAsString(TaskCardComponent.finishedTool("task-1", "web_search", "{}",
                new TaskCardComponent.ToolOutcome(REFUSED, 0, true, null)).render());

        assertThat(card).contains("⊘ web_search  (not approved)").doesNotContain("0 ms").doesNotContain("✗");
    }

    @Test
    void the_stored_refused_calls_are_drawn_alike_after_a_reload() throws Exception {
        String automatic = InterruptionAnswer.reject("call_1", "").refusal();
        List<ManagedMessage> history = List.of(
                stored(1, TurnMessage.user(List.of(new ContentPart.Text("Search the weather")))),
                stored(2, TurnMessage.toolCalls(List.of(new ToolCall("call_1", "web_search", Map.of("query", "x"))))),
                stored(3, TurnMessage.toolResult("call_1", "web_search", REFUSED, true).with("durationMs", 0L)),
                stored(4, TurnMessage.toolCalls(List.of(new ToolCall("call_2", "web_search", Map.of("query", "x"))))),
                stored(5, TurnMessage.toolResult("call_2", "web_search", automatic, true).with("durationMs", 0L)),
                stored(6, TurnMessage.assistant("It was not approved.")));

        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"),
                ai.mindconnect.chatui.ChatFixture.agent("researcher", "", "", "cfg"), history, null,
                MessageListComponent.SubAgentTreeProvider.NONE, new JsonMapperFactory(List.of()).create()).render());

        assertThat(page.split("⊘ web_search  \\(not approved\\)", -1)).hasSize(3);
        assertThat(page).doesNotContain("✗ web_search");
    }

    @Test
    void a_call_that_failed_while_running_keeps_its_failure_mark() {
        assertThat(TaskCardComponent.failedToolHeader("bash", 12, "Error: exit 1")).isEqualTo("✗ bash  (12 ms)");
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return ManagedMessage.of(new StoredMessage(message, sequence, Instant.now()));
    }
}
