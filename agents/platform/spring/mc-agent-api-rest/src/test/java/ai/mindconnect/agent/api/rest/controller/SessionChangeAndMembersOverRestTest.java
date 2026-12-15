package ai.mindconnect.agent.api.rest.controller;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.CAROL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.scope.Scope;

/**
 * What the REST API reaches of the Java API beside chatting: renaming a session, running it on another stored agent,
 * forking it, and the namespace's members — as the owner, as somebody else, signed out.
 */
class SessionChangeAndMembersOverRestTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(api.sessionController(), new AccessApiController(api.runtime));
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void the_owner_renames_a_session_switches_its_agent_and_forks_it() throws Exception {
        ManagedAgent scout = api.runtime.in(Scope.of(ACME, CAROL)).agentManagement().create(ManagedAgent.of(
                AgentDefinition.of("scout", "any").withDescription("Scouts.").withInstructions("Look.")));
        String alices = api.sessionOf(ALICE).id().value();
        api.actAs(ALICE);

        mvc.perform(patch("/api/sessions/{id}", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Plan\",\"agentId\":\"" + scout.id().value() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Plan"))
                .andExpect(jsonPath("$.agentId").value(scout.id().value()));
        mvc.perform(post("/api/sessions/{id}/fork", alices))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()))
                .andExpect(jsonPath("$.agentId").value(scout.id().value()));

        assertThat(api.runtime.in(Scope.system(ACME)).sessionManagement().getSessions(ALICE)).hasSize(2);
    }

    @Test
    void a_change_the_session_does_not_take_is_a_bad_request() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        api.actAs(ALICE);

        mvc.perform(patch("/api/sessions/{id}", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":\"" + BOB.value() + "\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));
        mvc.perform(patch("/api/sessions/{id}", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":\"agent-nobody-has\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("invalid"));
    }

    @Test
    void somebody_elses_session_is_not_found_one_only_read_is_forbidden_and_nobody_signed_in_is_refused()
            throws Exception {
        String alices = api.sessionOf(ALICE).id().value();

        api.actAs(BOB);
        mvc.perform(patch("/api/sessions/{id}", alices).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Mine\"}")).andExpect(status().isNotFound());
        mvc.perform(post("/api/sessions/{id}/fork", alices)).andExpect(status().isNotFound());

        api.actAs(CAROL);
        mvc.perform(patch("/api/sessions/{id}", alices).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Mine\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/sessions/{id}/fork", alices)).andExpect(status().isForbidden());

        api.actAs(null);
        mvc.perform(patch("/api/sessions/{id}", alices).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Mine\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/sessions/{id}/fork", alices)).andExpect(status().isUnauthorized());

        assertThat(api.runtime.in(Scope.system(ACME)).sessionManagement().findSession(SessionId.of(alices))
                .orElseThrow().title()).isEmpty();
    }

    @Test
    void the_manager_lists_and_sets_the_members_a_user_is_forbidden_and_nobody_signed_in_is_refused()
            throws Exception {
        api.actAs(CAROL);
        mvc.perform(get("/api/access/members")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].email").value(CAROL.value()))
                .andExpect(jsonPath("$.data[0].role").value("admin"))
                .andExpect(jsonPath("$.hasMore").value(false));
        mvc.perform(put("/api/access/members/{email}", "dave@acme.example").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"user\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("dave@acme.example"))
                .andExpect(jsonPath("$.role").value("user"));

        api.actAs(ALICE);
        mvc.perform(get("/api/access/members")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("forbidden"));
        mvc.perform(put("/api/access/members/{email}", "eve@acme.example").contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"admin\"}")).andExpect(status().isForbidden());

        api.actAs(null);
        mvc.perform(get("/api/access/members")).andExpect(status().isUnauthorized());
    }
}
