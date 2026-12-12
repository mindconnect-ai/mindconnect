package ai.mindconnect.agent.chat.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * A tool card drawn from the history said "(0 ms)" for every call: the duration the runtime
 * writes with a tool's result never reached the card. It does, from the stored message on.
 */
class ToolCardDurationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ai.mindconnect.agent.management.domain.ManagedAgent AGENT =
            ChatFixture.agent("coder", "", "", "cfg");

    @Test
    void theCardOfAStoredToolResultShowsHowLongTheCallTook() throws Exception {
        ManagedMessage question = stored(1, TurnMessage.user(List.of(new ContentPart.Text("Run sleep 2"))));
        ManagedMessage call = stored(2, TurnMessage.toolCalls(List.of(
                ToolCall.of("call_1", "bash", Map.of("command", "sleep 2")))));
        ManagedMessage result = stored(3, TurnMessage.toolResult("call_1", "bash", "HI", false)
                .with("durationMs", 2032L));
        ManagedMessage answer = stored(4, TurnMessage.assistant("HI"));

        assertThat(result.durationMillis()).hasValue(2032L);
        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), AGENT,
                List.of(question, call, result, answer), null, MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());
        assertThat(page).contains(TaskCardComponent.doneToolHeader("bash", 2032));
    }

    /** A stored sub-agent run has no measured duration; its card shows none rather than "(0 ms)". */
    @Test
    void theCardOfAStoredSubAgentRunClaimsNoDuration() throws Exception {
        var card = TaskCardComponent.historicSubAgent(
                new TaskCardComponent.SubAgentCall("task-sub-s-2", "web-researcher", "s-2", null),
                TaskCardComponent.subAgentChildList("s-2"),
                new TaskCardComponent.ToolOutcome("Paris.", 0L, false, null, false));

        String rendered = JSON.writeValueAsString(card.render());

        assertThat(rendered).contains("web-researcher").doesNotContain("0 ms");
    }

    @Test
    void aMessageWithoutAMeasuredDurationHasNone() {
        assertThat(stored(1, TurnMessage.assistant("HI")).durationMillis()).isEmpty();
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return ManagedMessage.of(new StoredMessage(message, sequence, Instant.now()));
    }
}
