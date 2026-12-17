package ai.mindconnect.agent.api.rest.controller;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.filestore.domain.StoredFile;

/**
 * Session files open only where the runtime shows the session, and a file attached by id must be one the caller
 * may read: someone else's session is not found and nothing is stored, someone else's file is a bad request.
 */
class SessionFileApiControllerOwnershipTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(api.sessionFileController());
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void someoneElsesSessionIsNotFoundAndNothingIsStored() throws Exception {
        String bobs = api.sessionOf(BOB).id().value();
        StoredFile alicesFile = saved("a.txt", ALICE);
        api.actAs(ALICE);

        mvc.perform(get("/api/sessions/{id}/attachments", bobs)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/{id}/attachments/{name}", bobs, "a.txt"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/sessions/{id}/attachments", bobs).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"" + alicesFile.id().value() + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(multipart("/api/sessions/{id}/attachments", bobs).file(new MockMultipartFile(
                        "file", "planted.txt", "text/plain", "x".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isNotFound());

        assertThat(api.as(ALICE, () -> api.fileStore().list())).containsExactly(alicesFile);
    }

    @Test
    void onlyAFileTheCallerMayReadIsAttachedById() throws Exception {
        String alices = api.sessionOf(ALICE).id().value();
        StoredFile bobsFile = saved("b.txt", BOB);
        api.actAs(ALICE);

        mvc.perform(post("/api/sessions/{id}/attachments", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"" + bobsFile.id().value() + "\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("not_found"));
        mvc.perform(post("/api/sessions/{id}/attachments", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"file-0123456789abcdef0123\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/sessions/{id}/attachments", alices)).andExpect(status().isOk());
    }

    private StoredFile saved(String name, UserId owner) throws Exception {
        return api.as(owner, () -> FileApiControllerOwnershipTest.saved(api.fileStore(), name, owner.value()));
    }
}
