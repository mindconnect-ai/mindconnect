package ai.mindconnect.agent.api.rest.workspace;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.rest.controller.ApiRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The files of a session over REST: listed, read, rewritten, zipped and deleted within the session's
 * directories, and neither outside them nor by another user.
 */
class SessionWorkspaceApiControllerTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;
    private Path work;
    private String session;

    @BeforeEach
    void setUp() throws Exception {
        work = Files.createDirectories(dir.resolve("work"));
        Files.createDirectories(work.resolve("src"));
        Files.writeString(work.resolve("src/notes.txt"), "first");
        Files.writeString(dir.resolve("secret.txt"), "not the session's");
        api = new ApiRuntime(dir);
        mvc = api.mvc(new SessionWorkspaceApiController(api.runtime));
        session = api.sessionOf(ALICE).id().value();
        api.runtime.scopeSupplier().callIn(Scope.of(ACME, ALICE), () -> api.runtime.sessionManagement()
                .changeDirectories(SessionId.of(session),
                        new SessionDirectories(Optional.of(work), List.of())));
        api.actAs(ALICE);
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void theFilesOfASessionAreListedReadRewrittenZippedAndDeleted() throws Exception {
        mvc.perform(get("/api/sessions/{id}/workspace/roots", session))
                .andExpect(jsonPath("$.data", Matchers.hasItem(work.toString())));
        mvc.perform(get("/api/sessions/{id}/workspace/files", session).param("root", work.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.entries[0].name").value("src"))
                .andExpect(jsonPath("$.entries[0].directory").value(true));
        mvc.perform(get("/api/sessions/{id}/workspace/files", session).param("root", work.toString())
                        .param("path", "src"))
                .andExpect(jsonPath("$.entries[0].path").value("src/notes.txt"));

        mvc.perform(get("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "src/notes.txt"))
                .andExpect(status().isOk()).andExpect(content().string("first"));
        mvc.perform(put("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "src/notes.txt").contentType(MediaType.TEXT_PLAIN).content("second"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("notes.txt"));
        assertThat(work.resolve("src/notes.txt")).hasContent("second");

        mvc.perform(get("/api/sessions/{id}/workspace/zip", session).param("root", work.toString()))
                .andExpect(status().isOk());
        mvc.perform(delete("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "src/notes.txt"))
                .andExpect(status().isNoContent());
        assertThat(work.resolve("src/notes.txt")).doesNotExist();
    }

    @Test
    void nothingOutsideTheSessionsDirectoriesIsReachedAndNothingByAnotherUser() throws Exception {
        mvc.perform(get("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "../secret.txt"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/{id}/workspace/files", session).param("root", dir.toString()))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "../secret.txt"))
                .andExpect(status().isNotFound());
        assertThat(dir.resolve("secret.txt")).exists();

        api.actAs(BOB);
        mvc.perform(get("/api/sessions/{id}/workspace/roots", session)).andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "src/notes.txt"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/sessions/{id}/workspace/content", session).param("root", work.toString())
                        .param("path", "src/notes.txt").contentType(MediaType.TEXT_PLAIN).content("bob"))
                .andExpect(status().isNotFound());
        assertThat(work.resolve("src/notes.txt")).hasContent("first");
    }
}
