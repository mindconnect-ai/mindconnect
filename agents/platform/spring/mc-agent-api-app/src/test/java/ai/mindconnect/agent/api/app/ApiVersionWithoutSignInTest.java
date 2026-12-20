package ai.mindconnect.agent.api.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import ai.mindconnect.agent.api.rest.controller.ApiVersion;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * With sign-in on, the API server answers {@code GET /api/version} to anybody — signed out or with a token that
 * is no good — with the SDK's version and the protocol, and leaves no session behind; the rest of the API, any
 * other method on the path and any path below it stay closed.
 */
@SpringBootTest(properties = {
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=true",
        "mindconnect.auth.jwt.issuer-uri=http://127.0.0.1:9/realms/test"
})
@AutoConfigureMockMvc
class ApiVersionWithoutSignInTest {

    @DynamicPropertySource
    static void tempDataDir(DynamicPropertyRegistry registry) {
        try {
            var dir = Files.createTempDirectory("mc-api-version-test");
            registry.add("mindconnect.data.base-dir", dir::toString);
            registry.add("mindconnect.tools.base-dir", dir::toString);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void signed_out_the_version_and_the_protocol_and_nothing_else() throws Exception {
        MockHttpServletResponse response = mvc.perform(get("/api/version"))
                .andExpect(status().isOk())
                .andReturn().getResponse();

        Map<String, Object> json = new ObjectMapper().readValue(response.getContentAsString(), new TypeReference<>() { });
        assertThat(json).containsOnlyKeys("version", "api");
        assertThat(json.get("api")).isEqualTo(2);
        assertThat(json.get("version")).isEqualTo(ApiVersion.current().version()).isNotEqualTo("unknown");
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).as("no session, no cookie").isEmpty();
        assertThat(response.getHeader("X-Mindconnect-Namespace")).as("no scope bound, no namespace told").isNull();
    }

    @Test
    void a_token_that_is_no_good_does_not_close_it() throws Exception {
        mvc.perform(get("/api/version").header(HttpHeaders.AUTHORIZATION, "Bearer mct_not-a-token"))
                .andExpect(status().isOk());
    }

    @Test
    void the_rest_of_the_api_stays_closed() throws Exception {
        mvc.perform(get("/api/agents")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/version")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/version/x")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/version/")).andExpect(status().isUnauthorized());
    }
}
