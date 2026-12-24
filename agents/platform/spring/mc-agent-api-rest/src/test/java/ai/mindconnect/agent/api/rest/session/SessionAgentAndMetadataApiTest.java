package ai.mindconnect.agent.api.rest.session;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.scope.Scope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * A session's own copy of its agent and its metadata over REST: a change stays in the session, the stored agent
 * is as it was, and another user's session is not found.
 */
class SessionAgentAndMetadataApiTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;
    private ManagedSession session;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new SessionAgentApiController(api.runtime, HostJson.MAPPER),
                new SessionMetadataApiController(api.runtime));
        session = api.sessionOf(ALICE);
        api.actAs(ALICE);
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aChangeToTheSessionsAgentStaysInTheSession() throws Exception {
        String id = session.id().value();
        mvc.perform(get("/api/sessions/{id}/agent", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("helper"))
                .andExpect(jsonPath("$.instructions").value("Work."));

        mvc.perform(patch("/api/sessions/{id}/agent", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instructions\":\"Work harder.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("helper"))
                .andExpect(jsonPath("$.instructions").value("Work harder."));

        mvc.perform(get("/api/sessions/{id}/agent", id)).andExpect(jsonPath("$.instructions").value("Work harder."));
        String stored = api.runtime.in(Scope.of(ApiRuntime.ACME, ApiRuntime.CAROL)).agentManagement()
                .findAgentById(session.agentId().orElseThrow()).orElseThrow().definition().instructions();
        assertThat(stored).isEqualTo("Work.");
        mvc.perform(patch("/api/sessions/{id}/agent", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"noSuchField\":1}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aClientKeepsItsOwnEntriesAboutASession() throws Exception {
        String id = session.id().value();

        mvc.perform(put("/api/sessions/{id}/metadata/{key}", id, "chatSection")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"Work\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.chatSection").value("Work"));
        mvc.perform(get("/api/sessions/{id}/metadata", id)).andExpect(jsonPath("$.chatSection").value("Work"));
    }

    @Test
    void whatTheRuntimeKeepsInTheMetadataIsNeitherAnsweredNorSet() throws Exception {
        String id = session.id().value();

        mvc.perform(get("/api/sessions/{id}/metadata", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.agentId").doesNotExist())
                .andExpect(jsonPath("$.agentDigest").doesNotExist());
        for (String key : new String[] {"title", "agentId", "status", "attachments", "workingDirectory"}) {
            mvc.perform(put("/api/sessions/{id}/metadata/{key}", id, key)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"x\"}"))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    void anotherUsersSessionIsNotFound() throws Exception {
        String bobs = api.sessionOf(BOB).id().value();

        mvc.perform(get("/api/sessions/{id}/agent", bobs)).andExpect(status().isNotFound());
        mvc.perform(patch("/api/sessions/{id}/agent", bobs).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"instructions\":\"Mine now.\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/{id}/metadata", bobs)).andExpect(status().isNotFound());
        mvc.perform(put("/api/sessions/{id}/metadata/{key}", bobs, "chatSection")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"value\":\"x\"}"))
                .andExpect(status().isNotFound());
    }
}
