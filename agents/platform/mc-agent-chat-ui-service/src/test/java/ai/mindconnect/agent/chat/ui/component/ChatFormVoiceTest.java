package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The composer's voice conversation: there only where the server serves one, and in both states of
 * the composer, because the conversation goes on across turns and is ended from the same button.
 */
class ChatFormVoiceTest {

    private static final SessionId SESSION = SessionId.of("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final AgentId AGENT = AgentId.of("11111111-2222-3333-4444-555555555555");
    private static final ObjectMapper JSON = new JsonMapperFactory(List.of()).create();

    private static JsonNode action(JsonNode actions, String id) {
        for (JsonNode a : actions) {
            if (id.equals(a.path("id").asText())) return a;
        }
        return null;
    }

    private static JsonNode actions(ChatFormComponent form) {
        return JSON.valueToTree(form.render()).path("actions");
    }

    @Test
    void without_a_voice_module_there_is_no_button() {
        assertThat(action(actions(new ChatFormComponent(SESSION, AGENT, false)), "voice")).isNull();
        assertThat(action(actions(new ChatFormComponent(SESSION, AGENT, true)), "voice")).isNull();
        assertThat(action(actions(new ChatFormComponent(SESSION, AGENT, false).withVoice(" ")), "voice")).isNull();
    }

    @Test
    void the_button_opens_the_websocket_for_this_chat_in_the_browser() {
        JsonNode voice = action(actions(new ChatFormComponent(SESSION, AGENT, false).withVoice("/chat/api/voice")),
                "voice");

        assertThat(voice).isNotNull();
        assertThat(voice.path("label").asText()).isEqualTo("Voice conversation");
        JsonNode trigger = voice.path("onClick");
        assertThat(trigger.path("behavior").asText()).isEqualTo("INVOKE");
        assertThat(trigger.path("handler").asText()).isEqualTo("mc-voice-conversation");
        assertThat(trigger.path("url").asText()).isEqualTo("/chat/api/voice?sessionId=" + SESSION.value());
        assertThat(trigger.path("payload").asText()).isEqualTo(ChatFormComponent.formId(SESSION));
    }

    /** Dictate stays as it is, beside it. */
    @Test
    void dictation_stays_beside_it() {
        JsonNode actions = actions(new ChatFormComponent(SESSION, AGENT, false).withVoice("/chat/api/voice"));

        assertThat(action(actions, "record").path("onClick").path("handler").asText()).isEqualTo("mc-record-audio");
    }

    @Test
    void the_button_survives_both_switches_of_the_composer() {
        var form = new ChatFormComponent(SESSION, AGENT, false).withVoice("/chat/api/voice");

        assertThat(action(actions(new ChatFormComponent(SESSION, AGENT, true).withVoice("/chat/api/voice")), "voice"))
                .as("a page rendered during a turn").isNotNull();
        for (var op : List.of(form.toStreaming(JSON), form.toIdle(JSON))) {
            JsonNode voice = action(JSON.valueToTree(op).path("attributes").path("actions"), "voice");
            assertThat(voice).isNotNull();
            assertThat(voice.path("type").asText()).as("a node the client can render").isNotEmpty();
            assertThat(voice.path("onClick").path("url").asText()).startsWith("/chat/api/voice?sessionId=");
        }
    }
}
