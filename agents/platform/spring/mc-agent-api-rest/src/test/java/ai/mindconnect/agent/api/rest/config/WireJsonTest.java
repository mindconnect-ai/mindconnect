package ai.mindconnect.agent.api.rest.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.api.rest.ApiRestAutoConfiguration;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.session.domain.SessionStatus;

/**
 * The REST API writes an enum value in lower snake case, the stores go on writing what they always wrote: the wire
 * is a copy of the host's mapper, so the data of an installation is read as before, and a client may send either.
 */
class WireJsonTest {

    private final com.fasterxml.jackson.databind.ObjectMapper wire = ApiRestAutoConfiguration.wire(HostJson.MAPPER);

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
    void the_wire_reads_either_case_and_the_host_reads_what_it_stored() throws Exception {
        assertThat(wire.readValue("\"needs_input\"", SessionStatus.class)).isEqualTo(SessionStatus.NEEDS_INPUT);
        assertThat(wire.readValue("\"NEEDS_INPUT\"", SessionStatus.class)).isEqualTo(SessionStatus.NEEDS_INPUT);
        assertThat(HostJson.MAPPER.readValue("\"NEEDS_INPUT\"", SessionStatus.class))
                .isEqualTo(SessionStatus.NEEDS_INPUT);
    }
}
