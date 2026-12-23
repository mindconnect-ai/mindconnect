package ai.mindconnect.agent.api.rest.apitoken;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.user.port.in.ApiTokenService;
import com.fasterxml.jackson.databind.JsonNode;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** A caller's API tokens over REST: the secret is answered when the token is made, and only then. */
class ApiTokenApiControllerTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new ApiTokenApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aTokenIsMadeWithItsSecretListedWithoutItAndRevokedByItsOwnerAlone() throws Exception {
        api.actAs(ALICE);
        JsonNode issued = HostJson.MAPPER.readTree(mvc.perform(post("/api/api-tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"ci\",\"expiresAt\":\"2099-01-01T00:00:00Z\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token.name").value("ci"))
                .andExpect(jsonPath("$.token.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.token.tokenHash").doesNotExist())
                .andReturn().getResponse().getContentAsString());
        String secret = issued.get("secret").asText();
        String id = issued.get("token").get("id").asText();
        assertThat(api.runtime.get(ApiTokenService.class).authenticate(secret)).isPresent();

        mvc.perform(get("/api/api-tokens"))
                .andExpect(jsonPath("$.data[*].id", Matchers.contains(id)))
                .andExpect(jsonPath("$.data[0].tokenHash").doesNotExist())
                .andExpect(content().string(Matchers.not(Matchers.containsString(secret))));

        api.actAs(BOB);
        mvc.perform(get("/api/api-tokens")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(delete("/api/api-tokens/{id}", id)).andExpect(status().isNotFound());

        api.actAs(ALICE);
        mvc.perform(delete("/api/api-tokens/{id}", id)).andExpect(status().isNoContent());
        assertThat(api.runtime.get(ApiTokenService.class).authenticate(secret)).isEmpty();
        mvc.perform(delete("/api/api-tokens/{id}", id)).andExpect(status().isNotFound());
    }

    @Test
    void aTokenWithoutAnExpiryNeverExpiresAndOneWithoutANameIsRefused() throws Exception {
        api.actAs(ALICE);

        mvc.perform(post("/api/api-tokens").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"forever\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token.expiresAt").value(Matchers.nullValue()));
        mvc.perform(post("/api/api-tokens").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));
    }
}
