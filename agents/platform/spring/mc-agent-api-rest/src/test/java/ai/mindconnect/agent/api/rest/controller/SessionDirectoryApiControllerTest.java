package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.rest.config.HostJson;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Changing a session's directories over REST: the keys are the session's own, someone else's session is unknown. */
class SessionDirectoryApiControllerTest {

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private final SessionFixture sessions = new SessionFixture();

    private MockMvc mvc(WorkingDirPolicy policy) {
        SessionDirectoryApiController controller = new SessionDirectoryApiController(
                new SessionDirectoryApiService(policy, sessions.registry()),
                new SessionAccess(sessions.runtime(), new CallerAccess(sessions.runtime())), sessions.registry(),
                org.mockito.Mockito.mock(ai.mindconnect.agent.management.port.in.ManagementRuntime.class),
                new WorkingDirBrowser(policy));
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

        mvc(WorkingDirPolicy.unrestricted()).perform(put("/api/sessions/" + session.id().value() + "/directories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"workingDirectory\":\"" + work + "\",\"additionalDirectories\":[\"" + lib + "\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.workingDirectory").value(work.toString()))
                .andExpect(jsonPath("$.additionalDirectories[0]").value(lib.toString()));
    }

    @Test
    void where_users_may_not_choose_a_directory_the_change_is_refused() throws Exception {
        Path work = Files.createDirectories(dir.resolve("work"));
        ManagedSession session = sessions.open("alice", null);
        callers.actAs("alice");

        mvc(WorkingDirPolicy.unrestricted().withChoice(false))
                .perform(put("/api/sessions/" + session.id().value() + "/directories")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"workingDirectory\":\"" + work + "\"}"))
                .andExpect(status().isBadRequest());
        assertThat(sessions.management().getSession(session.id()).directories().workingDirectory()).isEmpty();
    }

    @Test
    void someone_elses_session_is_not_found() throws Exception {
        ManagedSession session = sessions.open("bob", null);
        callers.actAs("alice");

        mvc(WorkingDirPolicy.unrestricted()).perform(put("/api/sessions/" + session.id().value() + "/directories")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"workingDirectory\":null}"))
                .andExpect(status().isNotFound());
    }
}
