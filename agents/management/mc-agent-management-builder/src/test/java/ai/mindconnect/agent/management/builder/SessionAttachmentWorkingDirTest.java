package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.AttachResult;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.vectorstore.domain.VectorStoreTemplate;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;

/**
 * The copy of an attached file lands in the session's own directory, and the prompt names its path. A chat working
 * in a project must still reach it with the file tools, which go only where the session's directories are. A failed
 * attach leaves no copy; a deleted session takes its copies, its store and its directory, once empty, along.
 */
@Timeout(60)
class SessionAttachmentWorkingDirTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private SessionAttachmentService attachments;

    @BeforeEach
    void setUp() throws Exception {
        // The real path, as the session's own directory is told: the temporary directory may lie behind a link.
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data.toRealPath()).userHomes().without(SessionTitleGeneratorPlugin.class)
                .plugin(new FileStorePlugin(), new SessionAttachmentPlugin(), new LlmConfigPlugin(), new VectorStorePlugin())
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", UserId.of("carol"));
        attachments = runtime.get(SessionAttachmentService.class);
        // Direct ingestion, no workflow engine; an empty file needs no embeddings either.
        runtime.scopeSupplier().callIn(Scope.system(ACME), () -> stores().saveTemplate(
                VectorStoreTemplate.of(VectorStoreTemplate.CHAT_UPLOADS, "embeddings")));
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void a_chat_working_in_a_project_reaches_its_uploads() throws Exception {
        Path project = as(() -> Files.createDirectories(home().homeOf(ANNA.value()).orElseThrow().resolve("project"))
                .toRealPath());
        SessionId session = sessionWorkingIn(project);

        AttachResult result = as(() -> attachments.upload(session, "report.md", "text/markdown", empty()));

        assertThat(result.success()).as(result.message()).isTrue();
        Path own = as(() -> home().sessionDirOf(ANNA.value(), session.value()).orElseThrow());
        ManagedSession after = as(() -> sessions().getSession(session));
        assertThat(pathOf(after, "report.md")).isEqualTo(own.resolve("uploads").resolve("report.md").toString());
        assertThat(after.directories().workingDirectory()).contains(project);
        assertThat(after.directories().additionalDirectories()).as("the uploads' directory is reachable")
                .containsExactly(own);

        as(() -> attachments.upload(session, "second.md", "text/markdown", empty()));
        assertThat(as(() -> sessions().getSession(session)).directories().additionalDirectories()).as("added once")
                .containsExactly(own);
    }

    @Test
    void a_chat_in_its_own_directory_or_above_it_gets_nothing_added() throws Exception {
        SessionId inOwn = as(() -> sessions().createSession(SessionSpec.of(ASSISTANT)).id());
        as(() -> sessions().changeDirectories(inOwn, new SessionDirectories(
                home().sessionDirOf(ANNA.value(), inOwn.value()), List.of())));
        SessionId inHome = sessionWorkingIn(as(() -> home().homeOf(ANNA.value()).orElseThrow()));

        for (SessionId session : List.of(inOwn, inHome)) {
            List<Path> before = as(() -> sessions().getSession(session)).directories().additionalDirectories();
            AttachResult result = as(() -> attachments.upload(session, "notes.md", "text/markdown", empty()));

            assertThat(result.success()).as(result.message()).isTrue();
            ManagedSession after = as(() -> sessions().getSession(session));
            assertThat(pathOf(after, "notes.md")).isNotNull();
            assertThat(after.directories().additionalDirectories()).isEqualTo(before);
        }
    }

    @Test
    void an_attach_that_fails_leaves_no_copy_in_the_uploads() throws Exception {
        SessionId session = as(() -> sessions().createSession(SessionSpec.of(ASSISTANT)).id());

        // Text to embed, and no embedding model configured: the ingestion fails.
        AttachResult result = as(() -> attachments.upload(session, "notes.txt", "text/plain",
                new ByteArrayInputStream("some text to index".getBytes(StandardCharsets.UTF_8))));

        assertThat(result.success()).as(result.message()).isFalse();
        Path uploads = as(() -> home().sessionDirOf(ANNA.value(), session.value()).orElseThrow()).resolve("uploads");
        assertThat(uploads.resolve("notes.txt")).doesNotExist();
        assertThat(as(() -> sessions().getSession(session)).attachments()).isEmpty();
    }

    @Test
    void a_deleted_session_takes_its_uploads_its_store_and_its_empty_directory_with_it() throws Exception {
        SessionId session = as(() -> sessions().createSession(SessionSpec.of(ASSISTANT)).id());
        AttachResult result = as(() -> attachments.upload(session, "report.md", "text/markdown", empty()));
        assertThat(result.success()).as(result.message()).isTrue();
        Path own = as(() -> home().sessionDirOf(ANNA.value(), session.value()).orElseThrow());
        assertThat(own.resolve("uploads").resolve("report.md")).exists();
        String store = result.store();
        assertThat(as(() -> stores().findDefinition(store))).isPresent();

        as(() -> {
            sessions().delete(session);
            return null;
        });

        assertThat(own).doesNotExist();
        assertThat(as(() -> stores().findDefinition(store))).isEmpty();
    }

    @Test
    void a_deleted_sessions_directory_with_more_than_uploads_stays() throws Exception {
        SessionId session = as(() -> sessions().createSession(SessionSpec.of(ASSISTANT)).id());
        as(() -> attachments.upload(session, "report.md", "text/markdown", empty()));
        Path own = as(() -> home().sessionDirOf(ANNA.value(), session.value()).orElseThrow());
        Files.writeString(own.resolve("notes.txt"), "mine");

        as(() -> {
            sessions().delete(session);
            return null;
        });

        assertThat(own.resolve("uploads")).doesNotExist();
        assertThat(own.resolve("notes.txt")).exists();
    }

    private SessionId sessionWorkingIn(Path directory) throws Exception {
        SessionId session = as(() -> sessions().createSession(SessionSpec.of(ASSISTANT)).id());
        as(() -> sessions().changeDirectories(session, new SessionDirectories(Optional.of(directory), List.of())));
        return session;
    }

    private static String pathOf(ManagedSession session, String fileName) {
        return session.attachments().stream().filter(file -> file.name().equals(fileName))
                .findFirst().flatMap(SessionAttachment::path).orElseThrow();
    }

    private SessionManagement sessions() {
        return runtime.get(SessionManagement.class);
    }

    private VectorStoreService stores() {
        return runtime.get(VectorStoreService.class);
    }

    private UserHome home() {
        return runtime.get(UserHome.class);
    }

    /** In Anna's scope: the homes are the namespace's. */
    private <T> T as(Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(AS_ANNA, body);
    }

    private static ByteArrayInputStream empty() {
        return new ByteArrayInputStream(new byte[0]);
    }
}
