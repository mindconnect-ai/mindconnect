package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.management.domain.ManagedSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Changing a session's directories over REST: the keys are the session's own, a session not there is unknown. */
class SessionDirectoryApiControllerTest {

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private final SessionFixture sessions = new SessionFixture();

    private MockMvc mvc() {
        org.mockito.Mockito.when(sessions.runtime().turnService())
                .thenReturn(org.mockito.Mockito.mock(TurnService.class));
        SessionDirectoryApiController controller = new SessionDirectoryApiController(
                new SessionDirectoryApiService(sessions.runtime()));
        return MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver())
                .setMessageConverters(HostJson.converters())
                .setControllerAdvice(new RequestRefusedAdvice()).build();
    }

    @Test
    void the_body_names_the_directories_as_the_session_does() throws Exception {
        Path work = Files.createDirectories(dir.resolve("work"));
        Path lib = Files.createDirectories(dir.resolve("lib"));
        ManagedSession session = sessions.open("alice", null);
        callers.actAs("alice");

        mvc().perform(put("/api/sessions/" + session.id().value() + "/directories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workingDirectory\":\"" + work + "\",\"additionalDirectories\":[\"" + lib + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workingDirectory").value(work.toString()))
                .andExpect(jsonPath("$.additionalDirectories[0]").value(lib.toString()));
    }

    @Test
    void a_session_that_is_not_there_is_not_found() throws Exception {
        callers.actAs("alice");

        mvc().perform(put("/api/sessions/" + SessionId.random().value() + "/directories")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"workingDirectory\":null}"))
                .andExpect(status().isNotFound());
    }
}
