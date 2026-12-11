package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.StoredFileUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.jackson.JsonMapperFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ResponseEntity;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** A stored file is downloaded as the Files API serves it: an attachment under its name, of its type. */
class VectorStoreFileDownloadTest {

    @TempDir
    Path dir;

    @Test
    void theFileComesAsAnAttachmentUnderItsName() throws Exception {
        FilesystemFileStore store = new FilesystemFileStore(dir, ScopeSupplier.fixed(new Namespace("test")),
                new JsonMapperFactory(List.of(new IdJsonModule())));
        var controller = new StoredFileUiController(new StoredFileUiService(store, null, null));
        StoredFile alices = store.save("notes.txt", "text/plain", text("hello"), "alice");

        ResponseEntity<InputStreamResource> own = controller.downloadStoredFile(alices.id().value(), UserId.of("alice"));

        assertThat(own.getStatusCode().value()).isEqualTo(200);
        assertThat(own.getHeaders().getFirst("Content-Disposition")).startsWith("attachment").contains("notes.txt");
        assertThat(own.getHeaders().getContentType().toString()).isEqualTo("text/plain");
        try (InputStream in = own.getBody().getInputStream()) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo("hello");
        }
    }

    private static InputStream text(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
