package ai.mindconnect.agentrest.service;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.llm.gateway.port.in.LlmEmbeddingGateway;
import ai.mindconnect.llm.management.port.out.LlmConfigRepository;
import ai.mindconnect.vectorstore.tools.VectorStoreTemplate;
import ai.mindconnect.vectorstore.tools.VectorStores;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.agent.jackson.IdJsonModule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * The copy of an attached file lands in the session's own directory, and the
 * prompt names its path. A chat working in a project must still reach it with
 * the file tools — which go only where the session's directories are.
 */
class SessionFileServiceWorkingDirTest {

    @TempDir
    Path temp;

    private ai.mindconnect.agentrest.SessionFixture sessions;
    private UserHome home;
    private StubFileStore files;
    private SessionFileService service;
    private VectorStores stores;

    @BeforeEach
    void setUp() {
        sessions = new ai.mindconnect.agentrest.SessionFixture();
        home = UserHome.of(temp.resolve("home").resolve("{user}").toString());
        files = new StubFileStore();
        stores = VectorStores.fromEnvironment(new ToolEnvironment() {
            @Override @SuppressWarnings("unchecked")
            public <T> Optional<T> get(Class<T> type) {
                if (type == JsonMapperFactory.class) return Optional.of((T) new JsonMapperFactory(List.of(new IdJsonModule())));
                if (type == LlmEmbeddingGateway.class) return Optional.of((T) mock(LlmEmbeddingGateway.class));
                if (type == LlmConfigRepository.class) return Optional.of((T) mock(LlmConfigRepository.class));
                if (type == ScopeSupplier.class) return Optional.of((T) ScopeSupplier.fixed(new Namespace("test")));
                return Optional.empty();
            }

            @Override
            public Optional<String> getString(String key) {
                return "dataBaseDir".equals(key) ? Optional.of(temp.resolve("data").toString()) : Optional.empty();
            }
        }).orElseThrow();
        // Direct ingestion — no workflow engine; an empty file needs no embeddings either.
        stores.registry().saveTemplate(new VectorStoreTemplate(SessionFileService.CHAT_UPLOADS_TEMPLATE,
                "embeddings", null, Map.of()));
        service = new SessionFileService(files, provider(stores), provider(null), sessions.runtime(),
                provider(null), temp.resolve("tools").toString(), provider(home),
                provider(null));
    }

    @Test
    void aChatWorkingInAProjectReachesItsUploads() throws Exception {
        Path project = Files.createDirectories(temp.resolve("project")).toRealPath();
        ManagedSession session = sessions.open("alice", project.toString());

        var result = service.attach(id(session), files.save("report.md", "text/markdown",
                new ByteArrayInputStream(new byte[0])));

        assertThat(result.success()).as(result.message()).isTrue();
        Path own = home.sessionDirOf("alice", session.id().value()).orElseThrow();
        ManagedSession after = sessions.management().find(session.id()).orElseThrow();
        assertThat(pathOf(after, "report.md")).isEqualTo(own.resolve("uploads").resolve("report.md").toString());
        assertThat(after.directories().workingDirectory()).contains(project);
        assertThat(after.directories().additionalDirectories()).as("the uploads' directory is reachable")
                .containsExactly(own);

        service.attach(id(session), files.save("second.md", "text/markdown",
                new ByteArrayInputStream(new byte[0])));
        assertThat(sessions.management().find(session.id()).orElseThrow().directories().additionalDirectories())
                .as("added once").containsExactly(own);
    }

    @Test
    void aDeletedSessionTakesItsUploadsItsStoreAndItsEmptyDirectoryWithIt() throws Exception {
        ManagedSession session = sessions.open("dave", null);
        var result = service.attach(id(session), files.save("report.md", "text/markdown",
                new ByteArrayInputStream(new byte[0])));
        assertThat(result.success()).as(result.message()).isTrue();
        Path own = home.sessionDirOf("dave", session.id().value()).orElseThrow();
        assertThat(own.resolve("uploads").resolve("report.md")).exists();
        String store = "session-" + session.id().value();
        assertThat(stores.registry().instance(store)).isPresent();

        service.deleted(id(session), session.userId());

        assertThat(own).doesNotExist();
        assertThat(stores.registry().instance(store)).isEmpty();
    }

    @Test
    void aDeletedSessionsDirectoryWithMoreThanUploadsStays() throws Exception {
        ManagedSession session = sessions.open("erin", null);
        service.attach(id(session), files.save("report.md", "text/markdown", new ByteArrayInputStream(new byte[0])));
        Path own = home.sessionDirOf("erin", session.id().value()).orElseThrow();
        Files.writeString(own.resolve("notes.txt"), "mine");

        service.deleted(id(session), session.userId());

        assertThat(own.resolve("uploads")).doesNotExist();
        assertThat(own.resolve("notes.txt")).exists();
    }

    @Test
    void aChatInItsOwnDirectory_orAboveIt_getsNothingAdded() throws Exception {
        ManagedSession inOwn = sessions.open("bob", null);
        inOwn = sessions.management().changeDirectories(inOwn.id(), new SessionDirectories(
                home.sessionDirOf("bob", inOwn.id().value()), List.of()));
        ManagedSession inHome = sessions.open("bob", home.homeOf("bob").orElseThrow().toString());

        for (ManagedSession session : List.of(inOwn, inHome)) {
            var result = service.attach(id(session), files.save("notes.md", "text/markdown",
                    new ByteArrayInputStream(new byte[0])));

            assertThat(result.success()).as(result.message()).isTrue();
            ManagedSession after = sessions.management().find(session.id()).orElseThrow();
            assertThat(pathOf(after, "notes.md")).isNotNull();
            assertThat(after.directories().additionalDirectories()).isEmpty();
        }
    }

    @Test
    void anImageIsCopiedIntoTheUploadsDirectoryToo() throws Exception {
        ManagedSession session = sessions.open("carol", null);
        byte[] pixels = {(byte) 0x89, 'P', 'N', 'G'};

        var result = service.attach(id(session), files.save("shot.png", "image/png",
                new ByteArrayInputStream(pixels)));

        assertThat(result.success()).as(result.message()).isTrue();
        Path copy = home.sessionDirOf("carol", session.id().value()).orElseThrow().resolve("uploads").resolve("shot.png");
        assertThat(copy).as("the file tools list it like any other upload").exists()
                .hasBinaryContent(pixels);
        assertThat(pathOf(sessions.management().find(session.id()).orElseThrow(), "shot.png"))
                .isEqualTo(copy.toString());

        service.deleteAttachment(id(session), "shot.png");
        assertThat(copy).as("detaching takes the copy with it").doesNotExist();
        assertThat(sessions.management().find(session.id()).orElseThrow().attachments()).isEmpty();
    }

    /** A failed attach lists no file in the chat, so it must leave no copy behind either. */
    @Test
    void anAttachThatFailsLeavesNoCopyInTheUploads() throws Exception {
        ManagedSession session = sessions.open("dave", null);

        // Text to embed, and an embedding gateway that answers nothing: the ingestion fails.
        var result = service.attach(id(session), files.save("notes.txt", "text/plain",
                new ByteArrayInputStream("some text to index".getBytes(java.nio.charset.StandardCharsets.UTF_8))));

        assertThat(result.success()).as(result.message()).isFalse();
        Path copy = home.sessionDirOf("dave", session.id().value()).orElseThrow().resolve("uploads").resolve("notes.txt");
        assertThat(copy).doesNotExist();
        assertThat(sessions.management().find(session.id()).orElseThrow().attachments()).isEmpty();
    }

    private static ai.mindconnect.agent.SessionId id(ManagedSession session) {
        return session.id();
    }

    private static String pathOf(ManagedSession session, String fileName) {
        return session.attachments().stream().filter(file -> file.name().equals(fileName))
                .findFirst().flatMap(SessionAttachment::path).orElseThrow();
    }

    // ── Stubs ──────────────────────────────────────────────────────────────

    /** Enough of a file store to hold bytes and hand them back. */
    private static final class StubFileStore implements FileStore {
        private final Map<FileId, byte[]> stored = new LinkedHashMap<>();
        private final Map<FileId, StoredFile> meta = new LinkedHashMap<>();

        @Override
        public StoredFile save(String name, String contentType, InputStream content,
                               String creator) throws IOException {
            return save(name, contentType, content);
        }

        @Override
        public StoredFile save(String name, String contentType, InputStream content) throws IOException {
            FileId id = FileId.of("file-" + UUID.randomUUID());
            byte[] bytes = content.readAllBytes();
            stored.put(id, bytes);
            StoredFile file = new StoredFile(id, name, contentType, bytes.length, Instant.now());
            meta.put(id, file);
            return file;
        }

        @Override public Optional<StoredFile> find(FileId id) { return Optional.ofNullable(meta.get(id)); }

        @Override public InputStream content(FileId id) { return new ByteArrayInputStream(stored.get(id)); }

        @Override public List<StoredFile> list() { return meta.values().stream().toList(); }

        @Override public void delete(FileId id) {
            stored.remove(id);
            meta.remove(id);
        }
    }

    /** The single-value ObjectProvider the service asks for its optional collaborators. */
    private static <T> ObjectProvider<T> provider(T value) {
        return new ObjectProvider<>() {
            @Override public T getObject() { return value; }
            @Override public T getObject(Object... args) { return value; }
            @Override public T getIfAvailable() { return value; }
            @Override public T getIfUnique() { return value; }
        };
    }
}
