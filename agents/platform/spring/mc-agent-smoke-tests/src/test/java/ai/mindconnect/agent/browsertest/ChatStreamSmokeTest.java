package ai.mindconnect.agent.browsertest;

import static ai.mindconnect.agent.browsertest.ApiClient.quoted;
import static ai.mindconnect.agent.browsertest.ApiClient.script;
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
        api.updateAgent(lead, Map.of("metadata", Map.of("subAgents", List.of(api.agentName(sub)))));
        String session = api.openSession(lead);
        assertThat(api.chatPage(session)).isNotEmpty();
        try (SseStream chat = api.attachChat(session); SseStream sessionStream = api.attach(session, 0)) {
            api.chatSubmit(session, script("call run_agent {\"name\":" + quoted(api.agentName(sub))
                    + ",\"message\":" + quoted(script("hold 400", "call smoke_change {\"text\":\"bg\"}", "answer Done."))
                    + ",\"background\":true}", "answer Started in the background."));

            JsonNode asked = sessionStream.await(SseStream.type("interruption_requested"));
            assertThat(asked.path("sequence").asLong()).as("asked once the lead's turn had ended")
                    .isGreaterThan(sessionStream.await(SseStream.type("done")).path("sequence").asLong());
            String callId = SseStream.eventOf(asked).path("interruption").path("call").path("callId").asText();

            chat.await(patch -> patch.toString().contains("interruption-" + callId));
            assertThat(chat.frames()).as("the open page was sent the card itself, not a page that happens to hold it")
                    .filteredOn(patch -> patch.toString().contains("interruption-" + callId))
                    .first().satisfies(patch -> assertThat(patch.toString()).doesNotContain("Started in the background."));
            assertThat(api.chatPage(session)).as("a page loaded now shows the card too")
                    .contains("interruption-" + callId);
        }
    }

    @Test
    void a_sub_agent_still_at_work_in_the_background_is_not_drawn_as_failed_on_a_page_loaded_meanwhile()
            throws Exception {
        String sub = api.createAgent("chat-background-worker", SmokeTools.WAIT);
        String lead = api.createAgent("chat-lead");
        api.updateAgent(lead, Map.of("metadata", Map.of("subAgents", List.of(api.agentName(sub)))));
        String session = api.openSession(lead);
        try (SseStream sessionStream = api.attach(session, 0)) {
            api.chatSubmit(session, script("call run_agent {\"name\":" + quoted(api.agentName(sub))
                    + ",\"message\":" + quoted(script("call smoke_wait {\"millis\":\"60000\"}", "answer Done."))
                    + ",\"background\":true}", "answer Started in the background."));
            sessionStream.await(SseStream.type("done"));
            api.awaitSession(session, state -> state.path("turnId").isNull());

            assertThat(api.chatPage(session)).as("its turn has not ended: it runs").contains("running…")
                    .doesNotContain("✗");
        }
    }

    @Test
    void a_stop_while_a_turn_waits_for_an_approval_takes_the_card_from_the_open_chat() throws Exception {
        String session = api.openSession(api.createAgent("chat-stop-asking", SmokeTools.CHANGE));
        assertThat(api.chatPage(session)).isNotEmpty();
        try (SseStream chat = api.attachChat(session); SseStream sessionStream = api.attach(session, 0)) {
            api.chatSubmit(session, script("call smoke_change {\"text\":\"x\"}", "answer Changed."));
            String callId = SseStream.eventOf(sessionStream.await(SseStream.type("interruption_requested"))).path("interruption").path("call").path("callId")
                    .asText();
            chat.await(patch -> patch.toString().contains("interruption-" + callId));

            assertThat(api.stop(session)).isEqualTo(204);

            chat.await(patch -> patch.toString().contains("\"REMOVE\"") && patch.toString().contains("interruption-" + callId));
            assertThat(api.chatPage(session)).as("a page loaded now asks nothing either")
                    .doesNotContain("interruption-" + callId);
        }
    }
}
