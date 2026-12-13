package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import ai.mindconnect.jackson.JsonMapperFactory;
import java.util.List;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A turn cancelled while its tool ran has a call and a failed stub result but
 * no answer; the next thing in the history is the user's next question.
 */
class MessageListCancelledTurnTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ai.mindconnect.agent.management.domain.ManagedAgent AGENT =
            ChatFixture.agent("coder", "", "", "cfg");

    @Test
    void theToolCardOfACancelledTurnIsDrawnAboveTheNextQuestionAsFailed() throws Exception {
        ManagedMessage question = stored(1, TurnMessage.user(List.of(new ContentPart.Text("Run sleep 25"))));
        ManagedMessage call = stored(2, TurnMessage.toolCalls(List.of(
                ToolCall.of("call_1", "bash", Map.of("command", "sleep 25")))));
        ManagedMessage stub = stored(3, TurnMessage.toolResult("call_1", "bash",
                "Cancelled by user before the tool finished", true));
        ManagedMessage followUp = stored(4, TurnMessage.user(List.of(new ContentPart.Text("What happened?"))));
        ManagedMessage answer = stored(5, TurnMessage.assistant("The command was cancelled."));

        String page = JSON.writeValueAsString(new MessageListComponent(
                new SessionId("s-1"), AGENT, List.of(question, call, stub, followUp, answer), null, MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());

        String cardId = "task-hist-" + stub.id();
        assertThat(page).contains(cardId);
        assertThat(page.indexOf(cardId)).isBetween(page.indexOf("Run sleep 25"), page.indexOf("What happened?"));
        assertThat(page).contains(TaskCardComponent.failedToolHeader("bash", 0));
        // Once, not again above the answer to the follow-up.
        assertThat(page.split(java.util.regex.Pattern.quote("\"" + cardId + "\""), -1)).hasSize(2);
    }

    /**
     * What is stored for a call its turn was stopped with says how long the call ran, and the turn
     * says that it was cancelled: the list shows both, the note under all the turn left.
     */
    @Test
    void aCancelledCallShowsItsStoredDurationAndTheTurnSaysItWasCancelled() throws Exception {
        TurnId stopped = TurnId.of("t-stopped");
        TurnId next = TurnId.of("t-next");
        ManagedMessage question = stored(1, TurnMessage.user(List.of(new ContentPart.Text("Run sleep 25"))).inTurn(stopped));
        ManagedMessage call = stored(2, TurnMessage.toolCalls(List.of(
                ToolCall.of("call_1", "bash", Map.of("command", "sleep 25")))).inTurn(stopped));
        ManagedMessage closing = ManagedMessage.of(new ai.mindconnect.agent.session.domain.StoredMessage(
                TurnMessage.toolResult("call_1", "bash", "Cancelled by user before the tool finished", true)
                        .with("durationMs", 1018L).inTurn(stopped).stored("m-3"), 3, java.time.Instant.now()));
        ManagedMessage followUp = stored(4, TurnMessage.user(List.of(new ContentPart.Text("What happened?"))).inTurn(next));
        ManagedMessage answer = stored(5, TurnMessage.assistant("The command was cancelled.").inTurn(next));
        MessageListComponent.StoredCallReader reader = new MessageListComponent.StoredCallReader() {
            @Override
            public List<TaskCardComponent> cardsFor(String parentToolCallId, String inputJson, String resultText) {
                return List.of();
            }

            @Override
            public boolean cancelled(TurnMessage message) {
                return stopped.equals(message.turnId());
            }
        };

        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), AGENT,
                List.of(question, call, closing, followUp, answer), null, reader, new JsonMapperFactory(List.of()).create()).render());

        assertThat(page).contains(TaskCardComponent.failedToolHeader("bash", 1018));
        assertThat(page).contains("turn-cancelled-t-stopped").contains("The turn was cancelled.")
                .doesNotContain("turn-cancelled-t-next");
        assertThat(page.indexOf("turn-cancelled-t-stopped"))
                .isBetween(page.indexOf(TaskCardComponent.failedToolHeader("bash", 1018)), page.indexOf("What happened?"));
    }

    /** The turn that wrote last was cancelled: the note ends the list, as the open page ended with it. */
    @Test
    void theNoteEndsTheListWhenTheLastTurnWasCancelled() throws Exception {
        TurnId stopped = TurnId.of("t-stopped");
        ManagedMessage question = stored(1, TurnMessage.user(List.of(new ContentPart.Text("Tell a story"))).inTurn(stopped));
        ManagedMessage cutOff = stored(2, TurnMessage.assistant("Once upon a time").inTurn(stopped));
        MessageListComponent.StoredCallReader reader = new MessageListComponent.StoredCallReader() {
            @Override
            public List<TaskCardComponent> cardsFor(String parentToolCallId, String inputJson, String resultText) {
                return List.of();
            }

            @Override
            public boolean cancelled(TurnMessage message) {
                return true;
            }
        };

        String page = JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), AGENT,
                List.of(question, cutOff), null, reader, new JsonMapperFactory(List.of()).create()).render());

        assertThat(page.indexOf("turn-cancelled-t-stopped")).isGreaterThan(page.indexOf("Once upon a time"));
        assertThat(page.split("\\Q\"turn-cancelled-t-stopped\"\\E", -1)).as("said once").hasSize(2);
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return new ManagedMessage(java.util.UUID.randomUUID().toString(), sequence, java.time.Instant.now(),
                message, OptionalLong.empty(), OptionalInt.empty());
    }
}
