package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.rest.auth.RequestRefusedAdvice;
import ai.mindconnect.agent.api.service.SessionFixture;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.auth.CallerAccess;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.jackson.JsonMapperFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Session files open only for the session's owner, and a file attached by id
 * must be one the caller may read. The checks come before the attach service,
 * which is why none is wired here.
 */
class SessionFileApiControllerOwnershipTest {

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private final SessionFixture sessions = new SessionFixture();
    private FileStore store;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        store = new FilesystemFileStore(dir, ScopeSupplier.withHome(new Namespace("test")), new JsonMapperFactory(List.of(new IdJsonModule())));
        var controller = new SessionFileApiController(store, null, new SessionAccess(sessions.runtime(), new CallerAccess(sessions.runtime())));
        mvc = MockMvcBuilders.standaloneSetup(controller).setCustomArgumentResolvers(callers.resolver())
                .setControllerAdvice(new RequestRefusedAdvice()).build();
    }

    @Test
    void someoneElsesSessionIsNotFoundAndNothingIsStored() throws Exception {
        String bobs = session("bob");
        StoredFile alicesFile = FileApiControllerOwnershipTest.saved(store, "a.txt", "alice");
        callers.actAs("alice");

        mvc.perform(get("/api/sessions/{id}/files", bobs)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/sessions/{id}/files", bobs).param("name", "a.txt"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/sessions/{id}/files", bobs).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"" + alicesFile.id().value() + "\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(multipart("/api/sessions/{id}/files", bobs).file(new MockMultipartFile(
                        "file", "planted.txt", "text/plain", "x".getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isNotFound());

        assertThat(store.list()).containsExactly(alicesFile);
    }

    @Test
    void onlyAFileTheCallerMayReadIsAttachedById() throws Exception {
        String alices = session("alice");
        StoredFile bobsFile = FileApiControllerOwnershipTest.saved(store, "b.txt", "bob");
        callers.actAs("alice");

        mvc.perform(post("/api/sessions/{id}/files", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"" + bobsFile.id().value() + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/sessions/{id}/files", alices).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileId\":\"file-0123456789abcdef0123\"}"))
                .andExpect(status().isBadRequest());
    }

    private String session(String owner) {
        return sessions.open(owner, null).id().value();
    }
}
