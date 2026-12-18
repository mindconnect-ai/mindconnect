package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * A call whose approval was refused — by the user, automatically because the same call was asked
 * again in the turn, or by the time limit because nobody answered — never ran: its card says so
 * instead of showing a failure that took "0 ms", and says which of them it was.
 */
class RefusedToolCardTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String REFUSED = InterruptionAnswer.reject("call_1", "not today").refusal();

    @Test
    void the_live_card_of_a_refused_call_says_it_was_not_approved() throws Exception {
        String card = JSON.writeValueAsString(TaskCardComponent.finishedTool("task-1", "web_search", "{}",
                new TaskCardComponent.ToolOutcome(REFUSED, 0, true, null, false)).render());

        assertThat(card).contains("⊘ web_search  (not approved)").doesNotContain("0 ms").doesNotContain("✗");
    }

    @Test
    void the_stored_refused_calls_are_drawn_alike_after_a_reload() throws Exception {
        String automatic = InterruptionAnswer.reject("call_1", "").refusal();
        List<ManagedMessage> history = List.of(
                stored(1, TurnMessage.user(List.of(new ContentPart.Text("Search the weather")))),
                stored(2, TurnMessage.toolCalls(List.of(ToolCall.of("call_1", "web_search", Map.of("query", "x"))))),
                stored(3, TurnMessage.toolResult("call_1", "web_search", REFUSED, true).with("durationMs", 0L)),
                stored(4, TurnMessage.toolCalls(List.of(ToolCall.of("call_2", "web_search", Map.of("query", "x"))))),
                stored(5, TurnMessage.toolResult("call_2", "web_search", automatic, true).with("durationMs", 0L)),
                stored(6, TurnMessage.assistant("It was not approved.")));

        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"),
                ChatFixture.agent("researcher", "", "", "cfg"), history, null,
                MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());

        assertThat(page.split("⊘ web_search  \\(not approved\\)", -1)).hasSize(3);
        assertThat(page).doesNotContain("✗ web_search");
    }

    @Test
    void a_call_whose_approval_nobody_answered_in_time_says_so_live_and_after_a_reload() throws Exception {
        String timedOut = InterruptionAnswer.reject("call_1", "Nobody answered the approval request within 5 seconds").refusal();
        String live = JSON.writeValueAsString(TaskCardComponent.finishedTool("task-1", "web_search", "{}",
                new TaskCardComponent.ToolOutcome(timedOut, 0, true, null, true)).render());
        List<ManagedMessage> history = List.of(
                stored(1, TurnMessage.user(List.of(new ContentPart.Text("Search the weather")))),
                stored(2, TurnMessage.toolCalls(List.of(ToolCall.of("call_1", "web_search", Map.of("query", "x"))))),
                stored(3, TurnMessage.interruption(ToolCall.of("call_1", "web_search", Map.of()), Interruption.TOOL_APPROVAL, Map.of())
                        .withInterruptionAnswer("a1", InterruptionAnswer.reject("call_1", "too late"), Instant.now(), true)),
                stored(4, TurnMessage.toolResult("call_1", "web_search", timedOut, true).with("durationMs", 0L)),
                stored(5, TurnMessage.toolCalls(List.of(ToolCall.of("call_2", "web_search", Map.of("query", "x"))))),
                stored(6, TurnMessage.interruption(ToolCall.of("call_2", "web_search", Map.of()), Interruption.TOOL_APPROVAL, Map.of())
                        .withInterruptionAnswer("a2", InterruptionAnswer.reject("call_2", "not today"), Instant.now(), false)),
                stored(7, TurnMessage.toolResult("call_2", "web_search", REFUSED, true).with("durationMs", 0L)),
                stored(8, TurnMessage.assistant("Nobody answered, then you said no.")));

        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"),
                ChatFixture.agent("researcher", "", "", "cfg"), history, null,
                MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());

        assertThat(live).contains("⊘ web_search  (approval timed out)").doesNotContain("(not approved)");
        assertThat(page).as("the time limit's rejection and the user's are told apart")
                .containsSubsequence("⊘ web_search  (approval timed out)", "⊘ web_search  (not approved)");
        assertThat(page.split("⊘ web_search  \\(approval timed out\\)", -1)).hasSize(2);
    }

    @Test
    void a_call_that_failed_while_running_keeps_its_failure_mark() {
        assertThat(TaskCardComponent.failedToolHeader("bash", 12, "Error: exit 1", false)).isEqualTo("✗ bash  (12 ms)");
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return ManagedMessage.of(new StoredMessage(message, sequence, Instant.now()));
    }
}
