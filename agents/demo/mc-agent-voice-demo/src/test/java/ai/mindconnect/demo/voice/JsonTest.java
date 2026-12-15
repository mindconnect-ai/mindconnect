package ai.mindconnect.demo.voice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.demo.voice.VoiceDemo.Json;

class JsonTest {

    @Test
    void a_command_carries_its_type_and_leaves_out_what_is_not_set() {
        assertThat(Json.command("start", "agentId", "a1", "language", null, "inputFormat", "wav"))
                .isEqualTo("{\"type\":\"start\",\"agentId\":\"a1\",\"inputFormat\":\"wav\"}");
        assertThat(Json.command("audio_end")).isEqualTo("{\"type\":\"audio_end\"}");
    }

    @Test
    void typed_text_is_escaped() {
        assertThat(Json.command("text", "text", "Er sagte \"hi\"\\\n\u0001"))
                .isEqualTo("{\"type\":\"text\",\"text\":\"Er sagte \\\"hi\\\"\\\\\\n\\u0001\"}");
    }

    @Test
    void an_event_is_read_with_its_numbers_flags_and_nested_values() {
        Map<String, Object> speech = Json.object(
                "{ \"type\" : \"speech\", \"sequence\": 2, \"text\": \"Gr\\u00fc\\u00df dich.\", \"contentType\": \"audio/wav\" }");
        assertThat(speech).containsEntry("type", "speech").containsEntry("sequence", 2L)
                .containsEntry("text", "Grüß dich.").containsEntry("contentType", "audio/wav");

        Map<String, Object> incomplete = Json.object("{\"type\":\"incomplete\",\"turnId\":\"t1\","
                + "\"interruptions\":[{\"id\":\"i1\",\"args\":{}},[]],\"ok\":true,\"none\":null,\"cost\":-1.5e-3}");
        assertThat((List<?>) incomplete.get("interruptions")).hasSize(2);
        assertThat(incomplete).containsEntry("ok", true).containsEntry("none", null).containsEntry("cost", -0.0015);
    }

    @Test
    void what_is_not_an_object_is_refused() {
        assertThatThrownBy(() -> Json.object("[1]")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.object("{\"type\":")).isInstanceOf(IllegalArgumentException.class);
    }
}
