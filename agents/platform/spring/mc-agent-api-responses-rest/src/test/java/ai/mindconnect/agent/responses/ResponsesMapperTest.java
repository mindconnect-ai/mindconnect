package ai.mindconnect.agent.responses;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.protocol.IncompleteReason;
import ai.mindconnect.agent.protocol.Response;
import ai.mindconnect.agent.protocol.ResponseStatus;
import ai.mindconnect.agent.protocol.item.ConversationItem;
import ai.mindconnect.agent.protocol.item.ConversationItemRecord;

/** A response on the wire: what was delegated, what is asked, and how it is answered. */
class ResponsesMapperTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ResponsesMapper mapper = new ResponsesMapper(JSON, UrlFetcher.publicOnly());

    @Test
    void aSubAgentCallWithoutItsTaskTextIsStillShown() {
        Response response = new Response("resp_1", "c1", "s1", "default-chat", ResponseStatus.COMPLETED, null, null,
                null, List.of(new ConversationItemRecord("item_1", 1,
                        new ConversationItem.AgentCall("call_1", "explorer", null, null))),
                null, null, Map.of(), Instant.EPOCH, Instant.EPOCH);

        var dto = mapper.toDto(response, "default-chat");

        assertThat(JSON.valueToTree(dto).toString())
                .contains("function_call", "run_agent", "explorer");
    }

    @Test
    void aTurnStoppedAtItsRoundCapSaysSo_notAsAToolCallLimitOpenAiCountsDifferently() {
        Response response = new Response("resp_1", "c1", "s1", "default-chat", ResponseStatus.INCOMPLETE,
                IncompleteReason.MAX_ROUNDS, null, null, List.of(), null, null, Map.of(), Instant.EPOCH, Instant.EPOCH);

        assertThat(JSON.valueToTree(mapper.toDto(response, "default-chat")).path("incomplete_details").toString())
                .isEqualTo("{\"reason\":\"max_rounds\"}");
    }

    @Test
    void aQuestionIsAnOutputItemInTheWordsOfTheInterruptionsResource() {
        var item = mapper.toOutputItem(new ConversationItemRecord("item_2", 2, new ConversationItem.InterruptionRequest(
                "call_2", "user_input", "ask_user", Map.of("question", "Which stage?"))));

        assertThat(JSON.valueToTree(item).toString()).isEqualTo("{\"id\":\"call_2\","
                + "\"kind\":\"user_input\",\"toolName\":\"ask_user\",\"details\":{\"question\":\"Which stage?\"},"
                + "\"type\":\"interruption_request\"}");
    }

    @Test
    void anAnswerIsAnInputItemWithADecisionOrAReplyInWords() throws Exception {
        assertThat(mapper.toItems(JSON.readTree("""
                [{"type": "interruption_response", "id": "call_1", "approved": true, "remember": "session"}]""")))
                .containsExactly(new ConversationItem.InterruptionResponse("call_1", true, true, null, null));
        assertThatThrownBy(() -> mapper.toItems(JSON.readTree("""
                [{"type": "interruption_response", "id": "call_1", "approved": true, "remember": true}]""")))
                .as("as on /api: the session is named").isInstanceOf(IllegalArgumentException.class);
        assertThat(mapper.toItems(JSON.readTree("""
                [{"type": "interruption_response", "id": "call_2", "text": "On staging"}]""")))
                .containsExactly(ConversationItem.InterruptionResponse.reply("call_2", "On staging"));
        assertThatThrownBy(() -> mapper.toItems(JSON.readTree("""
                [{"type": "interruption_response", "id": "call_2", "approved": true, "text": "On staging"}]""")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
