package ai.mindconnect.agent.management.initialdata;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FieldChangeTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void records_that_differ_only_in_times_and_version_are_the_same() {
        assertThat(FieldChange.between(
                Map.of("name", "a", "createdAt", "yesterday", "version", 3),
                Map.of("name", "a", "updatedAt", "today"), mapper)).isEmpty();
    }

    @Test
    void a_changed_api_key_is_reported_without_its_value() {
        var changes = FieldChange.between(
                Map.of("model", "old", "apiKey", "sk-stored-secret"),
                Map.of("model", "new", "apiKey", "${ANTHROPIC_API_KEY}"), mapper);

        assertThat(changes).containsExactlyInAnyOrder(
                new FieldChange("model", "old", "new"),
                new FieldChange("apiKey", "••••••••", "${ANTHROPIC_API_KEY}"));
    }

    @Test
    void an_encrypted_key_shows_as_encrypted() {
        assertThat(FieldChange.between(Map.of("apiKey", "enc:abc"), Map.of("apiKey", "other"), mapper))
                .containsExactly(new FieldChange("apiKey", "(encrypted)", "••••••••"));
    }

    @Test
    void a_field_only_the_stored_record_has_is_reported_as_dropped() {
        assertThat(FieldChange.between(Map.of("a", 1, "b", 2), Map.of("a", 1), mapper))
                .containsExactly(new FieldChange("b", "2", null));
    }
}
