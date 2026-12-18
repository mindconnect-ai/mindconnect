package ai.mindconnect.agent.api.rest.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;

import ai.mindconnect.agent.api.rest.controller.WireJson;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnMessageConverter;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.LlmModelProvider;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;

/**
 * The REST API spells an enum value in lower snake case, and reads that spelling alone; the stores go on writing
 * and reading what they always did: the wire is a copy of the host's mapper, so the data of an installation is
 * read as before.
 */
class WireJsonTest {

    private final ObjectMapper wire = WireJson.of(HostJson.MAPPER);

    @Test
    void the_wire_writes_lower_snake_case_and_the_stored_form_stays_as_it_was() throws Exception {
        Map<String, Object> body = Map.of("status", SessionStatus.NEEDS_APPROVAL);

        assertThat(wire.writeValueAsString(body)).isEqualTo("{\"status\":\"needs_approval\"}");
        assertThat(HostJson.MAPPER.writeValueAsString(body)).as("what a store writes")
                .isEqualTo("{\"status\":\"NEEDS_APPROVAL\"}");
        assertThat(wire.writeValueAsString(ApiError.of(ApiError.Code.NOT_FOUND, "gone")))
                .contains("\"code\":\"not_found\"");
    }

    @Test
    void the_wire_reads_lower_snake_case_alone_and_the_host_reads_what_it_stored() throws Exception {
        assertThat(wire.readValue("\"needs_input\"", SessionStatus.class)).isEqualTo(SessionStatus.NEEDS_INPUT);
        assertThatThrownBy(() -> wire.readValue("\"NEEDS_INPUT\"", SessionStatus.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("[idle, busy, needs_approval, needs_input]");
        assertThatThrownBy(() -> wire.readValue("\"asleep\"", SessionStatus.class))
                .isInstanceOf(InvalidFormatException.class);
        assertThat(HostJson.MAPPER.readValue("\"NEEDS_INPUT\"", SessionStatus.class))
                .isEqualTo(SessionStatus.NEEDS_INPUT);
    }

    @Test
    void an_enum_as_a_key_is_spelled_as_a_value() throws Exception {
        Map<SessionStatus, Integer> counted = Map.of(SessionStatus.NEEDS_APPROVAL, 2);
        TypeReference<Map<SessionStatus, Integer>> byStatus = new TypeReference<>() { };

        String json = wire.writeValueAsString(counted);

        assertThat(json).isEqualTo("{\"needs_approval\":2}");
        assertThat(wire.readValue(json, byStatus)).isEqualTo(counted);
        assertThatThrownBy(() -> wire.readValue("{\"NEEDS_APPROVAL\":2}", byStatus))
                .hasMessageContaining("needs_approval");
    }

    @Test
    void a_standard_provider_is_named_in_lower_case_on_the_wire_and_as_stored_in_the_store() throws Exception {
        LlmConfig config = LlmConfig.of("opus", StandardLlmModelProvider.ANTHROPIC, "claude-opus");

        assertThat(wire.writeValueAsString(config)).contains("\"provider\":\"anthropic\"");
        assertThat(HostJson.MAPPER.writeValueAsString(config)).as("what a store writes")
                .contains("\"provider\":\"ANTHROPIC\"");
        assertThat(wire.readValue("\"anthropic\"", LlmModelProvider.class)).isEqualTo(StandardLlmModelProvider.ANTHROPIC);
        assertThat(HostJson.MAPPER.readValue("\"ANTHROPIC\"", LlmModelProvider.class))
                .isEqualTo(StandardLlmModelProvider.ANTHROPIC);
        assertThatThrownBy(() -> wire.readValue("\"ANTHROPIC\"", LlmModelProvider.class))
                .hasMessageContaining("anthropic");
        assertThat(wire.readValue("\"scripted\"", LlmModelProvider.class)).as("a provider of the application")
                .isEqualTo(LlmModelProvider.of("scripted"));
        assertThat(wire.writeValueAsString(LlmModelProvider.of("scripted"))).isEqualTo("\"scripted\"");
    }

    @Test
    void a_message_has_its_type_and_image_detail_in_lower_case_on_the_wire_and_upper_case_in_the_session_file()
            throws Exception {
        TurnMessage message = TurnMessage.user(List.of(new ContentPart.Text("Look."), new ContentPart.Image(
                new ContentPart.MediaSource.FileId("file-1"), ContentPart.Image.Detail.HIGH, "a.png")));

        String json = wire.writeValueAsString(message);

        assertThat(json).contains("\"type\":\"user\"", "\"detail\":\"high\"").doesNotContain("USER", "HIGH");
        assertThat(wire.readValue(json, TurnMessage.class)).isEqualTo(message);
        assertThat(new TurnMessageConverter().toJson(message)).as("what a session file keeps")
                .containsEntry("type", "USER");
        assertThat(HostJson.MAPPER.writeValueAsString(message)).as("the host's mapper, the stores' form")
                .contains("\"type\":\"USER\"", "\"detail\":\"HIGH\"");
        assertThatThrownBy(() -> wire.readValue(json.replace("\"user\"", "\"USER\""), TurnMessage.class))
                .hasMessageContaining("[user, assistant, tool_call, tool_dispatched, tool_result, interruption]");
    }
}
