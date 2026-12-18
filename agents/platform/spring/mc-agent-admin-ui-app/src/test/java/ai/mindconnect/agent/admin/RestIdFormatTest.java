package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * What a REST client reads of an agent: its ids as plain strings, through the
 * mapper the application's web layer writes with — not only through a mapper
 * a test builds itself; its dates as ISO text.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        // On all interfaces, a process listening on 127.0.0.1 with the same port would get the requests.
        "server.address=127.0.0.1"
})
class RestIdFormatTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-rest-id-format-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    ObjectMapper webMapper;

    @Test
    void an_agent_in_the_list_carries_its_ids_as_strings() throws Exception {
        ResponseEntity<String> response = http.getForEntity("/api/agents", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        JsonNode agents = new ObjectMapper().readTree(response.getBody()).path("data");
        assertThat(agents.isArray()).isTrue();
        assertThat(agents).as("the seeded agents").isNotEmpty();
        for (JsonNode agent : agents) {
            JsonNode name = agent.path("definition").path("name");
            assertThat(agent.get("id").isTextual()).as("id of %s", name).isTrue();
            agent.path("definition").path("tools").forEach(tool -> assertThat(
                    tool.path("metadata").path("toolBindingId").isTextual()).as("tool id of %s", name).isTrue());
        }
        assertThat(response.getBody()).as("no id wrapped in an object").doesNotContain("\"value\"");
    }

    @Test
    void the_version_a_client_reads_first_answers_with_sign_in_off_too() throws Exception {
        ResponseEntity<String> response = http.getForEntity("/api/version", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode version = new ObjectMapper().readTree(response.getBody());
        assertThat(version.get("version").isTextual()).isTrue();
        assertThat(version.get("api").isInt()).isTrue();
        assertThat(version.get("api").asInt()).isEqualTo(2);
        assertThat(version.size()).isEqualTo(2);
    }

    @Test
    void one_agent_read_by_its_id_carries_it_as_a_string() throws Exception {
        String id = new ObjectMapper().readTree(http.getForEntity("/api/agents", String.class).getBody()).path("data")
                .get(0).get("id").asText();

        ResponseEntity<String> response = http.getForEntity("/api/agents/" + id, String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"id\":\"" + id + "\"").doesNotContain("\"value\"");
    }

    @Test
    void the_web_layer_writes_a_date_as_iso_text() throws Exception {
        assertThat(webMapper.writeValueAsString(Instant.parse("2026-12-15T10:15:30Z")))
                .isEqualTo("\"2026-12-15T10:15:30Z\"");
    }
}
