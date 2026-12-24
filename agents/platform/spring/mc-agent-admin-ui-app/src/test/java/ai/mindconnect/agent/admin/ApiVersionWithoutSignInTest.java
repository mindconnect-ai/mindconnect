package ai.mindconnect.agent.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import ai.mindconnect.agent.api.rest.controller.ApiVersion;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * With sign-in on, {@code GET /api/version} answers anybody — signed out, with a token that is no good, in a
 * namespace that is closed to them — with the SDK's version and the protocol, and leaves no session behind. Its
 * neighbours stay closed: the rest of the API, any other method on the path, any path below it.
 */
@SpringBootTest(properties = {
        // The admin's own frame and sign-in, which the app shell replaces where it is on.
        "shell.enabled=false",
        "mindconnect.encryption.secret-key=test-key-32-characters-long-abcd",
        "mindconnect.auth.enabled=true",
        // A client registration that is never called: nobody signs in here.
        "spring.security.oauth2.client.registration.keycloak.client-id=mc-test",
        "spring.security.oauth2.client.registration.keycloak.client-secret=unused",
        "spring.security.oauth2.client.registration.keycloak.authorization-grant-type=authorization_code",
        "spring.security.oauth2.client.registration.keycloak.redirect-uri={baseUrl}/login/oauth2/code/{registrationId}",
        "spring.security.oauth2.client.registration.keycloak.scope=openid",
        "spring.security.oauth2.client.provider.keycloak.authorization-uri=http://127.0.0.1:9/auth",
        "spring.security.oauth2.client.provider.keycloak.token-uri=http://127.0.0.1:9/token",
        "spring.security.oauth2.client.provider.keycloak.jwk-set-uri=http://127.0.0.1:9/certs",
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
    void a_namespace_that_does_not_exist_does_not_close_it() throws Exception {
        mvc.perform(get("/api/version").header("X-Mindconnect-Namespace", "nobody-here"))
                .andExpect(status().isOk());
    }

    @Test
    void a_browser_asking_for_html_gets_the_same_and_no_redirect() throws Exception {
        mvc.perform(get("/api/version").accept(MediaType.TEXT_HTML, MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    void a_page_of_another_origin_may_read_it() throws Exception {
        assertThat(mvc.perform(get("/api/version").header(HttpHeaders.ORIGIN, "vscode-webview://abc"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)).isNotNull();
    }

    @Test
    void signed_out_the_api_answers_its_one_error_shape_and_a_browser_page_still_goes_to_the_sign_in()
            throws Exception {
        mvc.perform(get("/api/agents"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthorized"))
                .andExpect(jsonPath("$.error").isNotEmpty())
                .andExpect(jsonPath("$.status").doesNotExist());
        mvc.perform(get("/admin/agents").accept(MediaType.TEXT_HTML))
                .andExpect(status().isFound())
                .andExpect(redirectedUrlPattern("**/login"));
        mvc.perform(get("/api/version")).andExpect(status().isOk());
    }

    @Test
    void the_rest_of_the_api_stays_closed() throws Exception {
        mvc.perform(get("/api/agents")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/version")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/version")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/version/x")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/versions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/version/")).andExpect(status().isUnauthorized());
    }
}
