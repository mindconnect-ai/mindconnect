package ai.mindconnect.smoke;

import static ai.mindconnect.smoke.ApiClient.quoted;
import static ai.mindconnect.smoke.ApiClient.script;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * The chat page's own stream, which carries the patches that draw a chat rather than a turn's events:
 * read only for whether what a user must see reaches it, never for how it is drawn.
 */
class ChatStreamSmokeTest extends RunningApplication {

    @Test
    void a_turn_sent_from_the_chat_page_is_drawn_on_its_stream() throws Exception {
        String session = api.openSession(api.createAgent("chat"));
        assertThat(api.chatPage(session)).isNotEmpty();
        try (SseStream chat = api.attachChat(session)) {
            api.chatSubmit(session, script("answer Drawn in the chat."));

            chat.await(patch -> patch.toString().contains("Drawn in the chat."));
        }
    }

    @Test
    void a_question_of_a_background_sub_agent_is_drawn_in_the_chat_while_the_lead_is_idle() throws Exception {
        String sub = api.createAgent("chat-background-asker", SmokeTools.CHANGE);
        String lead = api.createAgent("chat-lead");
        api.updateAgent(lead, Map.of("callableAgents", List.of(api.agentName(sub))));
        String session = api.openSession(lead);
        assertThat(api.chatPage(session)).isNotEmpty();
        try (SseStream chat = api.attachChat(session); SseStream sessionStream = api.attach(session, 0)) {
            api.chatSubmit(session, script("call run_agent {\"name\":" + quoted(api.agentName(sub))
                    + ",\"message\":" + quoted(script("call smoke_change {\"text\":\"bg\"}", "answer Done."))
                    + ",\"background\":true}", "answer Started in the background."));

            JsonNode card = SseStream.eventOf(sessionStream.await(SseStream.type("approval_requested")));
            String callId = card.path("text").asText();

            chat.await(patch -> patch.toString().contains("approval-" + callId));
            assertThat(api.chatPage(session)).as("a page loaded now shows the card too")
                    .contains("approval-" + callId);
        }
    }
}
