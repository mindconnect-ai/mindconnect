package ai.mindconnect.chatui.ui.component;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.OptionalLong;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * What a call asked is a message of its session, and the list draws nothing from it, open or
 * answered: the call's card and its result say what became of the call, as they did while the page
 * was open, and the card of an open question comes from what the turn service lists.
 */
class MessageListInterruptionTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TurnId TURN = TurnId.of("t-1");
    private static final ai.mindconnect.agent.management.domain.ManagedAgent AGENT =
            ai.mindconnect.chatui.ChatFixture.agent("operator", "", "", "cfg");

    private final ManagedMessage said = stored(1, TurnMessage.user("Deploy it.").inTurn(TURN));
    private final ManagedMessage call = stored(2,
            TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of("stage", "prod")))).inTurn(TURN));
    private final TurnMessage question = TurnMessage.interruption("c1", "deploy", Interruption.TOOL_APPROVAL,
            Map.of(Interruption.ARGUMENTS, Map.of("stage", "prod"))).inTurn(TURN).stored("m-3");
    private final ManagedMessage result = stored(4, TurnMessage.toolResult("c1", "deploy", "deployed", false).inTurn(TURN));
    private final ManagedMessage answer = stored(5, TurnMessage.assistant("It is deployed.").inTurn(TURN));

    @Test
    void anAnsweredQuestionInTheHistoryDrawsNothing() throws Exception {
        ManagedMessage answered = stored(3,
                question.withInterruptionAnswer("a1", InterruptionAnswer.approve("c1"), Instant.now(), false));

        assertThat(rendered(List.of(said, call, answered, result, answer)))
                .as("the call's card and its result, as the open page showed them")
                .isEqualTo(rendered(List.of(said, call, result, answer)))
                .contains("deployed").doesNotContain("interruption-c1");
    }

    @Test
    void anOpenQuestionInTheHistoryDrawsNothingEither() throws Exception {
        assertThat(rendered(List.of(said, call, stored(3, question))))
                .as("its card is what the turn service lists, not the message")
                .isEqualTo(rendered(List.of(said, call))).doesNotContain("interruption-c1");
    }

    @Test
    void aQuestionDrawnASecondTimeTakesTheCardThePageHasOfItAway() throws Exception {
        var card = ai.mindconnect.ui.model.UiList.Item.of("interruption-c1", "deploy");

        String patch = JSON.writeValueAsString(MessageListComponent.appendInterruptionCard(new SessionId("s-1"), card));

        // Both shapes the card may have on a page — rendered with the list, or appended before — go first.
        assertThat(JSON.readTree(patch).findValues("op")).extracting(com.fasterxml.jackson.databind.JsonNode::asText)
                .containsExactly("REMOVE", "REMOVE", "APPEND");
        assertThat(patch.indexOf("interruption-wrapper-interruption-c1")).isLessThan(patch.indexOf("\"APPEND\""));
    }

    @Test
    void aQuestionThatWaitsNoLongerTakesItsCardAwayInBothShapes() throws Exception {
        String removed = JSON.writeValueAsString(MessageListComponent.removeInterruptionCard("b1"));

        assertThat(removed).contains("interruption-wrapper-interruption-b1").contains("\"interruption-b1\"");
    }

    private static String rendered(List<ManagedMessage> history) throws Exception {
        return JSON.writeValueAsString(new MessageListComponent(new SessionId("s-1"), AGENT, history, null,
                MessageListComponent.StoredCallReader.NONE, new JsonMapperFactory(List.of()).create()).render());
    }

    private static ManagedMessage stored(int sequence, TurnMessage message) {
        return new ManagedMessage("m-" + sequence, sequence, Instant.parse("2026-01-01T10:00:00Z"), message,
                OptionalLong.empty(), OptionalInt.empty());
    }
}
