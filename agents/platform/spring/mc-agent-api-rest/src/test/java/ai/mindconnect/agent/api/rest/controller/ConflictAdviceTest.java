package ai.mindconnect.agent.api.rest.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import ai.mindconnect.agent.api.rest.dto.ConflictJson;
import ai.mindconnect.agent.api.rest.service.ConflictException;
import ai.mindconnect.common.StaleVersionException;

class ConflictAdviceTest {

    private final ConflictAdvice advice = new ConflictAdvice();

    @Test
    void a_stale_save_answers_409_with_both_versions() throws Exception {
        ResponseEntity<ConflictJson> response = advice.conflict(new StaleVersionException("Agent", "planner", 3, 5));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(new ObjectMapper().writeValueAsString(response.getBody())).isEqualTo(
                "{\"error\":\"Agent planner was changed meanwhile (edited version 3, stored version 5)\","
                        + "\"code\":\"STALE_VERSION\",\"expectedVersion\":3,\"storedVersion\":5}");
    }

    @Test
    void every_other_conflict_has_the_same_fields() throws Exception {
        ResponseEntity<ConflictJson> response = advice.conflict(
                new ConflictException(ConflictJson.Code.NAME_TAKEN, "A skill named 'release' already exists"));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(new ObjectMapper().writeValueAsString(response.getBody())).isEqualTo(
                "{\"error\":\"A skill named 'release' already exists\",\"code\":\"NAME_TAKEN\","
                        + "\"expectedVersion\":null,\"storedVersion\":null}");
    }
}
