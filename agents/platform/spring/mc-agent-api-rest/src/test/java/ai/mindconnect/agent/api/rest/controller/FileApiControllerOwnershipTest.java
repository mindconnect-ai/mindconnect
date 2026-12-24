package ai.mindconnect.agent.api.rest.controller;

import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ACME;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.ALICE;
import static ai.mindconnect.agent.api.rest.controller.ApiRuntime.BOB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * A file is its uploader's: listed for them, read and deleted by them. A file
 * stored before uploaders were recorded stays readable by id, but is neither
 * listed nor deletable. The runtime's file store checks it, as the access
 * plugin decorates it.
 */
class FileApiControllerOwnershipTest {

    @TempDir
    Path dir;

    private ApiRuntime api;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        api = new ApiRuntime(dir);
        mvc = api.mvc(api.fileController());
    }

    @AfterEach
    void tearDown() {
        api.close();
    }

    @Test
    void anUploadIsTheCallersAndTheListHoldsOnlyTheirOwn() throws Exception {
        api.actAs(ALICE);
        mvc.perform(multipart("/api/files").file(
                        new MockMultipartFile("file", "a.txt", "text/plain", bytes("a"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(ALICE.value()));
        StoredFile bobs = asSystem(store -> store.save("b.txt", "text/plain", in("b"), BOB.value()));
        asSystem(store -> store.save("old.txt", "text/plain", in("old")));

        mvc.perform(get("/api/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("a.txt"));

        api.actAs(BOB);
        mvc.perform(get("/api/files"))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(bobs.id().value()));
    }

    @Test
    void someoneElsesFileIsNotFound() throws Exception {
        StoredFile bobs = asSystem(store -> store.save("b.txt", "text/plain", in("b"), BOB.value()));
        String id = bobs.id().value();

        api.actAs(ALICE);
        mvc.perform(get("/api/files/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/{id}/content", id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/{id}/usage", id)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/files/{id}", id)).andExpect(status().isNotFound());
        assertThat(found(bobs)).isPresent();

        api.actAs(BOB);
        mvc.perform(get("/api/files/{id}/usage", id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.chats").isEmpty()).andExpect(jsonPath("$.stores").isEmpty());
        mvc.perform(get("/api/files/{id}/content", id))
                .andExpect(status().isOk())
                .andExpect(content().string("b"));
        mvc.perform(delete("/api/files/{id}", id)).andExpect(status().isNoContent());
        assertThat(found(bobs)).isEmpty();
    }

    @Test
    void aFileFromBeforeCreatorsIsReadableByIdButNeitherListedNorDeletable() throws Exception {
        StoredFile old = asSystem(store -> store.save("old.txt", "text/plain", in("old")));
        String id = old.id().value();

        api.actAs(ALICE);
        mvc.perform(get("/api/files/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("old.txt"));
        mvc.perform(get("/api/files/{id}/content", id))
                .andExpect(status().isOk())
                .andExpect(content().string("old"));
        mvc.perform(get("/api/files")).andExpect(jsonPath("$.data").isEmpty());
        mvc.perform(delete("/api/files/{id}", id)).andExpect(status().isNotFound());
        assertThat(found(old)).isPresent();
    }

    @Test
    void anUnknownIdIsNotFound() throws Exception {
        api.actAs(ALICE);

        mvc.perform(get("/api/files/{id}", "file-0123456789abcdef0123")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/files/{id}", "file-0123456789abcdef0123")).andExpect(status().isNotFound());
    }

    @Test
    void a_file_with_an_odd_name_and_content_type_downloads_with_an_encoded_name() throws Exception {
        StoredFile odd = asSystem(store -> store.save("a\"b\r\nSet-Cookie: x=1 \u00e4.txt", "not a type",
                in("h"), ALICE.value()));

        api.actAs(ALICE);
        var response = mvc.perform(get("/api/files/{id}/content", odd.id().value()))
                .andExpect(status().isOk())
                .andExpect(content().string("h"))
                .andReturn().getResponse();

        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment;")
                .contains("filename*=UTF-8''" + odd.name().replace(" ", "%20"))
                .doesNotContain("\r", "\n");
        assertThat(response.getHeader("Set-Cookie")).isNull();
        assertThat(response.getContentType()).isEqualTo("application/octet-stream");
    }

    @Test
    void a_value_no_file_id_can_have_is_not_found() throws Exception {
        api.actAs(ALICE);

        mvc.perform(get("/api/files/{id}/content", "NOT_AN_ID")).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/{id}", "NOT_AN_ID")).andExpect(status().isNotFound());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static InputStream in(String text) {
        return new ByteArrayInputStream(bytes(text));
    }

    private interface StoreCall {
        StoredFile on(FileStore store) throws IOException;
    }

    private StoredFile asSystem(StoreCall call) throws Exception {
        return api.runtime.scopeSupplier().callIn(Scope.system(ACME), () -> call.on(api.fileStore()));
    }

    private Optional<StoredFile> found(StoredFile file) throws Exception {
        return api.runtime.scopeSupplier().callIn(Scope.system(ACME), () -> api.fileStore().find(file.id()));
    }

    static StoredFile saved(FileStore store, String name, String owner) throws IOException {
        return store.save(name, "text/plain", in(name), owner);
    }
}
