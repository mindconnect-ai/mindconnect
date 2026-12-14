package ai.mindconnect.agent.admin.ui.vectorstore;

import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.filestore.adapter.file.FilesystemFileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Download button of the vector-store files tab runs on the browser
 * session, since the Files API takes bearer tokens only — and hands the
 * signed-in user exactly what the Files API would: their own files and those
 * stored before creators were recorded, nobody else's.
 */
class StoredFileUiServiceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    @TempDir
    Path dir;

    private FilesystemFileStore store;
    private StoredFileUiService service;

    @BeforeEach
    void setUp() {
        store = new FilesystemFileStore(dir, ScopeSupplier.withHome(new Namespace("test")),
                new JsonMapperFactory(List.of(new IdJsonModule())));
        service = new StoredFileUiService(store, null, null);
    }

    @Test
    void theSignedInUserDownloadsTheirOwnFilesButNotSomebodyElses() throws Exception {
        StoredFile alices = store.save("notes.txt", "text/plain", text("hello"), "alice");
        StoredFile legacy = store.save("old.txt", "text/plain", text("before creators"), null);

        UiResponse.File own = (UiResponse.File) service.download(alices.id().value(), ALICE);
        assertThat(own.name()).isEqualTo("notes.txt");
        assertThat(own.contentType()).isEqualTo("text/plain");
        assertThat(own.attachment()).isTrue();
        assertThat(body(own)).isEqualTo("hello");
        assertNotFound(UUID.randomUUID().toString(), ALICE);

        assertNotFound(alices.id().value(), BOB);
        assertThat(body((UiResponse.File) service.download(legacy.id().value(), BOB))).isEqualTo("before creators");
    }

    @Test
    void only_the_user_who_uploaded_a_file_deletes_it() throws Exception {
        StoredFile alices = store.save("notes.txt", "text/plain", text("hello"), "alice");
        StoredFile legacy = store.save("old.txt", "text/plain", text("before creators"), null);
        StoredFileUiService deleting = new StoredFileUiService(store, null,
                new VectorStoreUiService(null, null, null, null, null) {
                    @Override
                    public UiPage overview(String openTab) {
                        return UiPage.of(VectorStoreUiService.PAGE, UiStack.of("files"));
                    }
                });

        deleting.delete(alices.id().value(), BOB);
        deleting.delete(legacy.id().value(), BOB);
        assertThat(store.find(alices.id())).isPresent();
        assertThat(store.find(legacy.id())).as("readable by everybody is not deletable by everybody").isPresent();

        deleting.delete(alices.id().value(), ALICE);
        assertThat(store.find(alices.id())).isEmpty();
    }

    @Test
    void aMalformedIdIsAnsweredLikeAnUnknownFile() throws Exception {
        assertNotFound("Not An Id", ALICE);
        assertThat(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(service.usage("../x", ALICE)))
                .contains("There is no file");
    }

    private void assertNotFound(String id, UserId caller) {
        assertThatThrownBy(() -> service.download(id, caller))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("NOT_FOUND"));
    }

    private static InputStream text(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private static String body(UiResponse.File file) throws Exception {
        try (InputStream in = file.content().open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
