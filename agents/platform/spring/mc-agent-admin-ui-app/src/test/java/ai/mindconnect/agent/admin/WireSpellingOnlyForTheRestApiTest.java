package ai.mindconnect.agent.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.session.domain.SessionStatus;

/**
 * The REST starter spells enum values in lower snake case in the bodies of its own controllers alone: a controller
 * of the host in the same application, and the workflow API, read and write JSON as the host's mapper does.
 */
@SpringBootTest(properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=false",
        "mindconnect.persistence=file"})
@AutoConfigureMockMvc
@Import(WireSpellingOnlyForTheRestApiTest.HostController.class)
class WireSpellingOnlyForTheRestApiTest {

    record Thing(SessionStatus status) {
    }

    /** A controller of the host, as a customer or mc-commercial adds one. */
    @RestController
    static class HostController {

        @GetMapping("/host/thing")
        Thing thing() {
            return new Thing(SessionStatus.NEEDS_APPROVAL);
        }

        @GetMapping("/host/things")
        List<Thing> things() {
            return List.of(new Thing(SessionStatus.BUSY));
        }

        @PostMapping("/host/thing")
        Thing echo(@RequestBody Thing thing) {
            return thing;
        }

        @GetMapping("/host/broken")
        Thing broken() {
            throw new IllegalStateException("broken");
        }

        @ExceptionHandler(IllegalStateException.class)
        ResponseEntity<Thing> refused() {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new Thing(SessionStatus.NEEDS_INPUT));
        }
    }

    @DynamicPropertySource
    static void dataDirectory(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-wire-spelling-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void the_rest_api_answers_in_lower_case_and_refuses_upper_case() throws Exception {
        String created = mvc.perform(post("/api/agents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"definition\":{\"name\":\"wire-check\",\"modelSettings\":{\"model\":\"any\"}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("active"))
                .andReturn().getResponse().getContentAsString();
        String id = new ObjectMapper().readTree(created).path("id").asText();

        mvc.perform(patch("/api/agents/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"DEPRECATED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(get("/api/agents")).andExpect(jsonPath("$.data[?(@.id == '" + id + "')].status").value("active"));
        mvc.perform(get("/api/sessions/session-nobody-has")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
    }

    @Test
    void a_controller_of_the_host_keeps_the_hosts_spelling_for_one_a_list_a_body_read_and_an_error() throws Exception {
        mvc.perform(get("/host/thing")).andExpect(jsonPath("$.status").value("NEEDS_APPROVAL"));
        mvc.perform(get("/host/things")).andExpect(jsonPath("$[0].status").value("BUSY"));
        mvc.perform(post("/host/thing").contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"IDLE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IDLE"));
        mvc.perform(get("/host/broken")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value("NEEDS_INPUT"));
    }

    @Test
    void the_workflow_api_takes_and_answers_its_body_as_before() throws Exception {
        String hello = """
                {"type":"workflow","name":"shout","resultFrom":"greeting","params":["name"],
                 "steps":[{"type":"assignvariables","name":"greet","assignResultToVar":"greeting",
                           "variableAssignments":[{"varName":"greeting","expressionOrVarName":"HELLO ${name}!"}]}]}""";

        mvc.perform(put("/api/workflows/shout").contentType(MediaType.APPLICATION_JSON).content(hello))
                .andExpect(status().isOk());
        JsonNode result = new ObjectMapper().readTree(mvc.perform(post("/api/workflows/shout/run")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"ADA\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        org.assertj.core.api.Assertions.assertThat(result.path("outcome").asText()).isEqualTo("SUCCESS");
        org.assertj.core.api.Assertions.assertThat(result.path("result").asText()).isEqualTo("HELLO ADA!");
    }
}
