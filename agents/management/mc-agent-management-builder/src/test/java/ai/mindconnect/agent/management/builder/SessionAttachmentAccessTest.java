package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.directory.UserHome;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.AttachResult;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;

/**
 * A session's attached files as the access plugin hands them out. Anna attaches to her session and detaches again;
 * Ben, another user of the namespace, finds no session to attach to, and his attempt stores, copies and indexes
 * nothing; Carol, the namespace's admin, reads what Anna's session holds but attaches nothing; nobody reaches
 * nothing. Deleting the session takes its copies along.
 */
@Timeout(60)
class SessionAttachmentAccessTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId BEN = UserId.of("ben");
    private static final UserId CAROL = UserId.of("carol");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private SessionAttachmentService attachments;
    private SessionId annas;

    @BeforeEach
    void setUp() throws Exception {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).userHomes().without(SessionTitleGeneratorPlugin.class)
                .plugin(new FileStorePlugin(), new SessionAttachmentPlugin(), new LlmConfigPlugin(), new VectorStorePlugin())
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        attachments = runtime.get(SessionAttachmentService.class);
        annas = as(AS_ANNA, () -> runtime.get(SessionManagement.class).createSession(SessionSpec.of(ASSISTANT)).id());
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_owner_attaches_an_image_and_detaches_it_again() throws Exception {
        AttachResult result = as(AS_ANNA, () -> attachments.upload(annas, "shot.png", "image/png", in("png"), Indexing.NONE));

        assertThat(result.success()).as(result.message()).isTrue();
        assertThat(uploaded()).containsExactly("shot.png");
        assertThat(uploads().resolve("shot.png")).hasContent("png");
        assertThat(as(AS_ANNA, () -> session().attachments())).singleElement()
                .satisfies(file -> assertThat(file.id()).contains(result.file().id().value()));

        as(AS_ANNA, () -> {
            attachments.detach(annas, "shot.png");
            return null;
        });

        assertThat(uploaded()).isEmpty();
        assertThat(as(AS_ANNA, () -> session().attachments())).isEmpty();
    }

    @Test
    void the_owner_attaches_a_stored_file_of_her_own_but_not_another_users() throws Exception {
        StoredFile annasFile = as(AS_ANNA, () -> files().save("a.png", "image/png", in("a"), ANNA.value()));
        StoredFile bensFile = as(AS_BEN, () -> files().save("b.png", "image/png", in("b"), BEN.value()));

        assertThat(as(AS_ANNA, () -> attachments.attach(annas, annasFile.id(), Indexing.NONE))).get()
                .satisfies(result -> assertThat(result.success()).as(result.message()).isTrue());
        assertThat(as(AS_ANNA, () -> attachments.attach(annas, bensFile.id(), Indexing.NONE))).isEmpty();
        assertThat(uploaded()).containsExactly("a.png");
    }

    @Test
    void another_user_and_nobody_find_no_session_and_their_attempt_leaves_nothing_behind() throws Exception {
        StoredFile bensFile = as(AS_BEN, () -> files().save("b.png", "image/png", in("b"), BEN.value()));

        for (Scope stranger : List.of(AS_BEN, AS_NOBODY)) {
            for (Callable<?> call : List.<Callable<?>>of(
                    () -> attachments.upload(annas, "mine.png", "image/png", in("x"), Indexing.NONE),
                    () -> attachments.attach(annas, bensFile.id(), Indexing.NONE),
                    () -> {
                        attachments.detach(annas, "shot.png");
                        return null;
                    },
                    () -> attachments.getIndexedChunks(annas))) {
                assertThatThrownBy(() -> as(stranger, call)).isInstanceOf(NotFoundException.class)
                        .isNotInstanceOf(AccessDeniedException.class)
                        .hasMessage("There is no session " + annas.value());
            }
        }

        assertThat(as(AS_BEN, () -> files().list())).containsExactly(bensFile);
        assertThat(uploaded()).isEmpty();
        assertThat(as(AS_ANNA, () -> session().attachments())).isEmpty();
    }

    @Test
    void the_overseer_reads_the_session_but_attaches_and_detaches_nothing() throws Exception {
        as(AS_ANNA, () -> attachments.upload(annas, "shot.png", "image/png", in("png"), Indexing.NONE));
        StoredFile carolsFile = as(AS_CAROL, () -> files().save("c.png", "image/png", in("c"), CAROL.value()));

        assertThat(as(AS_CAROL, () -> attachments.getIndexedChunks(annas))).isEmpty();
        for (Callable<?> call : List.<Callable<?>>of(
                () -> attachments.upload(annas, "mine.png", "image/png", in("x"), Indexing.NONE),
                () -> attachments.attach(annas, carolsFile.id(), Indexing.NONE),
                () -> {
                    attachments.detach(annas, "shot.png");
                    return null;
                })) {
            assertThatThrownBy(() -> as(AS_CAROL, call)).isInstanceOf(AccessDeniedException.class);
        }

        assertThat(as(AS_CAROL, () -> files().list())).containsExactly(carolsFile);
        assertThat(uploaded()).containsExactly("shot.png");
        assertThat(as(AS_ANNA, () -> session().attachments())).hasSize(1);
    }

    @Test
    void deleting_the_session_takes_its_copies_and_its_empty_directory_along() throws Exception {
        as(AS_ANNA, () -> attachments.upload(annas, "shot.png", "image/png", in("png"), Indexing.NONE));
        Path own = ownDirectory().orElseThrow();
        assertThat(uploaded()).containsExactly("shot.png");

        as(AS_ANNA, () -> {
            runtime.get(SessionManagement.class).delete(annas);
            return null;
        });

        assertThat(own).doesNotExist();
    }

    private ManagedSession session() {
        return runtime.get(SessionManagement.class).getSession(annas);
    }

    private Path uploads() throws Exception {
        return ownDirectory().orElseThrow().resolve("uploads");
    }

    /** Anna's session's own directory, in the namespace's homes, without making it. */
    private Optional<Path> ownDirectory() throws Exception {
        return as(AS_SYSTEM, () -> runtime.get(UserHome.class).existingSessionDirOf(ANNA.value(), annas.value()));
    }

    /** The names of the copies in Anna's session's uploads, without making the directory. */
    private List<String> uploaded() throws Exception {
        Optional<Path> dir = ownDirectory().map(own -> own.resolve("uploads")).filter(Files::isDirectory);
        if (dir.isEmpty()) return List.of();
        try (Stream<Path> files = Files.list(dir.get())) {
            return files.map(file -> file.getFileName().toString()).sorted().toList();
        }
    }

    private FileStore files() {
        return runtime.get(FileStore.class);
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }

    private static InputStream in(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }
}
