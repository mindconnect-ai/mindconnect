package ai.mindconnect.agent.chat.ui.page;

import ai.mindconnect.agent.chat.ChatFixture;
import ai.mindconnect.agent.chat.ui.component.ChatFormComponent;
import ai.mindconnect.agent.chat.ui.component.MessageListComponent;
import ai.mindconnect.agent.chat.ui.component.ToolCallHistory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import ai.mindconnect.jackson.JsonMapperFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The typing bubble's life in one turn: it appears as the turn begins, at the
 * bottom of the conversation, goes while the turn waits for an answer, and
 * every way the turn can end takes it away again.
 */
class ChatPageTypingBubbleTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ai.mindconnect.agent.management.domain.ManagedAgent AGENT =
            ChatFixture.agent("coder", "", "", "cfg");
    private static final String TYPING = "bot-typing-s-1";
    private static final ai.mindconnect.ui.model.UiList.Item CANCELLED =
            ToolCallHistory.cancelledNotice(ai.mindconnect.agent.loop.domain.TurnId.of("t-1"));

    private final ai.mindconnect.agent.management.domain.ManagedSession session =
            ChatFixture.session("u", AGENT, null, List.of());
    private final ChatPage page = new ChatPage(session, AGENT, List.of(), null, false,
            MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create());

    private List<JsonNode> ops(Object patch) {
        var out = new ArrayList<JsonNode>();
        JSON.valueToTree(patch).path("patches").forEach(out::add);
        return out;
    }

    private static JsonNode op(List<JsonNode> ops, String op, String targetId) {
        return ops.stream()
                .filter(o -> op.equals(o.path("op").asText()) && targetId.equals(o.path("targetId").asText()))
                .findFirst().orElse(null);
    }

    private String scrollPane() {
        return "chat-scroll-" + session.id().value();
    }

    @Test
    void theBubbleComesAsTheTurnBeginsAndSitsAfterTheList() {
        var ops = ops(page.streamStart(TYPING));

        // After the list, not in it: cards appended to the list land above it.
        JsonNode append = op(ops, "APPEND", scrollPane());
        assertThat(append).as("the typing bubble goes into the scroll pane").isNotNull();
        JsonNode row = append.path("node");
        assertThat(row.path("id").asText()).isEqualTo(TYPING);
        assertThat(row.path("cssClass").asText()).isEqualTo("chat-typing-row");
        JsonNode bubble = row.path("children").get(0);
        assertThat(bubble.path("type").asText())
                .as("a spinner: role=status, named by its title")
                .isEqualTo("spinner");
        assertThat(bubble.path("title").asText()).isEqualTo("The assistant is typing");
        assertThat(bubble.path("cssClass").asText()).isEqualTo("chat-typing");
        assertThat(bubble.has("label")).as("dots only, no text").isFalse();
        assertThat(JSON.valueToTree(page.streamStart(TYPING)).toString())
                .doesNotContain("AI is thinking");

        assertThat(op(ops, "MERGE", ChatFormComponent.formId(session.id())))
                .as("the composer switches without losing its textarea")
                .isNotNull();
    }

    @Test
    void aClientOpeningThePageMidTurnGetsTheBubbleOnItsOwn() {
        var ops = ops(page.streamTyping(TYPING));

        assertThat(ops).hasSize(1);
        assertThat(op(ops, "APPEND", scrollPane()).path("node").path("id").asText()).isEqualTo(TYPING);
    }

    @Test
    void aTurnThatWaitsForAnAnswerIsNotTyping() {
        var ops = ops(page.streamWaiting(TYPING));

        assertThat(ops).hasSize(1);
        assertThat(op(ops, "REMOVE", TYPING)).isNotNull();
    }

    @Test
    void theFirstTokenReplacesTheBubbleWithTheReply() {
        var ops = ops(page.streamFirstToken("bot-pending-1", TYPING));

        assertThat(op(ops, "REMOVE", TYPING)).isNotNull();
        assertThat(ops.indexOf(op(ops, "REMOVE", TYPING)))
                .as("gone before the reply bubble takes its place")
                .isZero();
        assertThat(ops.get(1).path("op").asText()).isEqualTo("APPEND");
    }

    /** A turn without a single token — tools only, a failure, Stop — still had the bubble. */
    @Test
    void everyEndOfTheTurnTakesTheBubbleAwayAndKeepsTheDraft() {
        for (var patch : new Object[]{page.streamDone(TYPING), page.streamError("boom", TYPING), page.streamCancelled(TYPING, CANCELLED)}) {
            var ops = ops(patch);
            assertThat(op(ops, "REMOVE", TYPING)).isNotNull();
            assertThat(op(ops, "MERGE", ChatFormComponent.formId(session.id())))
                    .as("back to Send by MERGE, so the text typed during the turn stays")
                    .isNotNull();
            assertThat(op(ops, "REPLACE", ChatFormComponent.formId(session.id()))).isNull();
        }
    }

    /** Stop is the user's own choice: the chat notes it, it never calls it a failure. */
    @Test
    void aCancelledTurnIsNotedAsCancelledNotAsAFailure() {
        String cancelled = JSON.valueToTree(page.streamCancelled(TYPING, CANCELLED)).toString();

        assertThat(cancelled).contains("The turn was cancelled.")
                .doesNotContain("The turn failed")
                .doesNotContain("error-message");
        assertThat(JSON.valueToTree(page.streamError("boom", TYPING)).toString())
                .as("a real failure still says so")
                .contains("The turn failed").contains("error-message");
    }

    /** The notice says once that the turn failed, then the failure's own words. */
    @Test
    void aFailedTurnSaysOnceThatItFailed() {
        String failed = JSON.valueToTree(page.streamError("Error decrypting value", TYPING)).toString();

        assertThat(failed.split("The turn failed", -1)).hasSize(2);
        assertThat(failed).contains("Error decrypting value");
    }
}
