package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** What the model said before it called a tool stays in the chat once the history is drawn again. */
class MessageListToolCallTextTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ManagedAgent AGENT = ChatFixture.agent("coder", "", "", "cfg");

    @Test
    void the_text_of_a_message_that_calls_a_tool_is_drawn_before_the_tools_card() throws Exception {
        ManagedMessage question = stored(1, TurnMessage.user(List.of(new ContentPart.Text("Weather in Bern?"))));
        ManagedMessage call = stored(2, TurnMessage.toolCalls(List.of(
                ToolCall.of("call_1", "web_search", Map.of("query", "Bern weather")))).withText("Let me look that up."));
        ManagedMessage result = stored(3, TurnMessage.toolResult("call_1", "web_search", "sunny", false));
        ManagedMessage answer = stored(4, TurnMessage.assistant("It is sunny in Bern."));

        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), AGENT,
                List.of(question, call, result, answer), null, MessageListComponent.StoredCallReader.NONE,
                new JsonMapperFactory(List.of()).create()).render());

        String cardId = "task-hist-" + result.id();
        assertThat(page).contains("Let me look that up.", cardId);
        assertThat(page.indexOf("Let me look that up.")).isLessThan(page.indexOf(cardId));
        assertThat(page.indexOf(cardId)).isLessThan(page.indexOf("It is sunny in Bern."));
        assertThat(page.split(Pattern.quote("\"" + cardId + "\""), -1)).hasSize(2);
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return new ManagedMessage(UUID.randomUUID().toString(), sequence, Instant.now(), message,
                OptionalLong.empty(), OptionalInt.empty());
    }
}
