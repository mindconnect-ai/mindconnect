package ai.mindconnect.agent.api.rest.subagent;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;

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
 * Trying a sub-agent over REST: a run that fails answers why and leaves no session behind, and only who may write
 * to the chat starts one.
 */
class SubAgentTestApiControllerTest {

    private static final String HELLO = "{\"message\":\"Hello\"}";

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;
    private ManagedSession chat;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(new SubAgentTestApiController(api.runtime));
        chat = api.sessionOf(ALICE);
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void aRunThatFailsAnswersWhyAndLeavesNoSessionBehind() throws Exception {
        api.actAs(ALICE);

        mvc.perform(post("/api/sessions/{id}/sub-agents/{agent}/test", chat.id().value(), "helper")
                        .contentType(MediaType.APPLICATION_JSON).content(HELLO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("failed"))
                .andExpect(jsonPath("$.asked").isEmpty());

        assertThat(api.runtime.in(Scope.system(ACME)).sessionManagement().getChildSessions(chat.id())).isEmpty();
    }

    @Test
    void aTestNeedsAMessageAnAgentAndAChatOfTheCallers() throws Exception {
        api.actAs(ALICE);
        mvc.perform(post("/api/sessions/{id}/sub-agents/{agent}/test", chat.id().value(), "helper")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\" \"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/sessions/{id}/sub-agents/{agent}/test", chat.id().value(), "nobody")
                        .contentType(MediaType.APPLICATION_JSON).content(HELLO))
                .andExpect(status().isNotFound());

        api.actAs(BOB);
        mvc.perform(post("/api/sessions/{id}/sub-agents/{agent}/test", chat.id().value(), "helper")
                        .contentType(MediaType.APPLICATION_JSON).content(HELLO))
                .andExpect(status().isNotFound());
    }
}
