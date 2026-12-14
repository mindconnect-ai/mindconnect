package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.file.ReadableFileService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.converter.ResourceHttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A file is its uploader's: listed for them, read and deleted by them. A file
 * stored before uploaders were recorded stays readable by id, but is neither
 * listed nor deletable.
 */
class FileApiControllerOwnershipTest {

    @TempDir
    Path dir;

    private final TestCallers callers = new TestCallers();
    private FileStore store;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(new Namespace("test"));
        store = new FilesystemFileStore(dir, scope, new JsonMapperFactory(List.of(new IdJsonModule())));
        mvc = MockMvcBuilders.standaloneSetup(new FileApiController(new FileApiService(store,
                        new ReadableFileService(store, scope))))
                .addFilters(callers.binding(scope, new Namespace("test")))
                // Spring's own JSON converter knows no module of the installation; the app's mapper does.
                .setMessageConverters(new ResourceHttpMessageConverter(), new StringHttpMessageConverter(),
                        new MappingJackson2HttpMessageConverter(new JsonMapperFactory(List.of(new IdJsonModule(), new JavaTimeModule())).create()))
                .setCustomArgumentResolvers(callers.resolver()).build();
    }

    @Test
    void anUploadIsTheCallersAndTheListHoldsOnlyTheirOwn() throws Exception {
        callers.actAs("alice");
        mvc.perform(multipart("/api/files").file(
                        new MockMultipartFile("file", "a.txt", "text/plain", bytes("a"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creator").value("alice"));
        StoredFile bobs = store.save("b.txt", "text/plain", in("b"), "bob");
        store.save("old.txt", "text/plain", in("old"));

        mvc.perform(get("/api/files"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("a.txt"));

        callers.actAs("bob");
        mvc.perform(get("/api/files"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(bobs.id().value()));
    }

    @Test
    void someoneElsesFileIsNotFound() throws Exception {
        StoredFile bobs = store.save("b.txt", "text/plain", in("b"), "bob");
        String id = bobs.id().value();

        callers.actAs("alice");
        mvc.perform(get("/api/files/{id}", id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/{id}/content", id)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/files/{id}", id)).andExpect(status().isNotFound());
        assertThat(store.find(bobs.id())).isPresent();

        callers.actAs("bob");
        mvc.perform(get("/api/files/{id}/content", id))
                .andExpect(status().isOk())
                .andExpect(content().string("b"));
        mvc.perform(delete("/api/files/{id}", id)).andExpect(status().isNoContent());
        assertThat(store.find(bobs.id())).isEmpty();
    }

    @Test
    void aFileFromBeforeCreatorsIsReadableByIdButNeitherListedNorDeletable() throws Exception {
        StoredFile old = store.save("old.txt", "text/plain", in("old"));
        String id = old.id().value();

        callers.actAs("alice");
        mvc.perform(get("/api/files/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("old.txt"));
        mvc.perform(get("/api/files/{id}/content", id))
                .andExpect(status().isOk())
                .andExpect(content().string("old"));
        mvc.perform(get("/api/files")).andExpect(jsonPath("$").isEmpty());
        mvc.perform(delete("/api/files/{id}", id)).andExpect(status().isNotFound());
        assertThat(store.find(old.id())).isPresent();
    }

    @Test
    void anUnknownIdIsNotFound() throws Exception {
        callers.actAs("alice");

        mvc.perform(get("/api/files/{id}", "file-0123456789abcdef0123")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/files/{id}", "file-0123456789abcdef0123")).andExpect(status().isNotFound());
    }

    @Test
    void a_file_with_an_odd_name_and_content_type_downloads_with_an_encoded_name() throws Exception {
        StoredFile odd = store.save("a\"b\r\nSet-Cookie: x=1 \u00e4.txt", "not a type", in("h"), "alice");

        callers.actAs("alice");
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
        callers.actAs("alice");

        mvc.perform(get("/api/files/{id}/content", "NOT_AN_ID")).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/{id}", "NOT_AN_ID")).andExpect(status().isNotFound());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static InputStream in(String text) {
        return new ByteArrayInputStream(bytes(text));
    }

    static StoredFile saved(FileStore store, String name, String owner) throws IOException {
        return store.save(name, "text/plain", in(name), owner);
    }
}
