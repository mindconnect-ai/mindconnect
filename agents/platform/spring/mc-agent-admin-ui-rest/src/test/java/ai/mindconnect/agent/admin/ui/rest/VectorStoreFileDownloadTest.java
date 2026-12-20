package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.vectorstore.StoredFileUiService;
import ai.mindconnect.agent.admin.ui.vectorstore.StoredFileBinding;
import ai.mindconnect.ui.endpoint.UiRouter;
import ai.mindconnect.ui.endpoint.spring.UiEndpointRouterFunction;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * A stored file is downloaded over HTTP as the Files API serves it: an attachment under its name, of its type, never
 * sniffed; one whose type does not read comes as bytes.
 */
class VectorStoreFileDownloadTest {

    @TempDir
    Path dir;

    @Test
    void theFileComesAsAnAttachmentUnderItsName() throws Exception {
        FilesystemFileStore store = new FilesystemFileStore(dir, ScopeSupplier.withHome(new Namespace("test")),
                new JsonMapperFactory(List.of(new IdJsonModule())));
        var router = AdminUi.answerRefusals(new UiRouter()
                .add(StoredFileBinding.bind(new StoredFileUiService(store, null, null))));
        UiRequestCustomizer alice = (http, request) -> request.value(UserId.class, () -> UserId.of("alice"));
        MockMvc mvc = MockMvcBuilders.routerFunctions(UiEndpointRouterFunction.of(router, List.of(alice))).build();
        StoredFile alices = store.save("notes.txt", "text/plain", text("hello"), "alice");
        StoredFile odd = store.save("odd.bin", "not a type", text("odd"), "alice");

        var own = mvc.perform(get("/admin/vector-stores/files/" + alices.id().value() + "/content"))
                .andReturn().getResponse();

        assertThat(own.getStatus()).isEqualTo(200);
        assertThat(own.getHeader("Content-Disposition")).startsWith("attachment").contains("notes.txt");
        assertThat(own.getContentType()).isEqualTo("text/plain");
        assertThat(own.getHeader("Content-Length")).isNull();
        assertThat(own.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(own.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("hello");
        assertThat(mvc.perform(get("/admin/vector-stores/files/" + odd.id().value() + "/content")).andReturn()
                .getResponse().getContentType()).isEqualTo("application/octet-stream");
        assertThat(mvc.perform(get("/admin/vector-stores/files/file-nope/content")).andReturn().getResponse()
                .getStatus()).isEqualTo(404);
    }

    private static InputStream text(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
