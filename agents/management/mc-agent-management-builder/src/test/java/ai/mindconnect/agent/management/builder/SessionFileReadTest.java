package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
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
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.ContentPart.MediaSource;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.MediaReader;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.filestore.FileStorePlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.vectorstore.plugin.VectorStorePlugin;

/**
 * The files a session refers to, read through the session: whoever may read Anna's session reads the file she
 * attached and the one a message of hers shows, Carol the overseer included, while the file store itself still hands
 * Carol none of Anna's files. A file the session does not refer to is not reached this way, not even by Anna; Ben
 * and nobody find no session. A model reads a session's file the same way.
 */
@Timeout(60)
class SessionFileReadTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");
    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");
    private static final UserId CAROL = UserId.of("carol");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, UserId.of("ben"));
    private static final Scope AS_CAROL = Scope.of(ACME, CAROL);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private SessionAttachmentService attachmentService;
    private SessionId annas;
    private FileId attached;

    @BeforeEach
    void setUp() throws Exception {
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).userHomes().without(SessionTitleGeneratorPlugin.class)
                .plugin(new FileStorePlugin(), new SessionAttachmentPlugin(), new LlmConfigPlugin(), new VectorStorePlugin())
                .build();
        runtime.namespaceService().create(ACME.value(), "Acme", CAROL);
        attachmentService = runtime.get(SessionAttachmentService.class);
        annas = as(AS_ANNA, () -> runtime.get(SessionManagement.class).createSession(SessionSpec.of(ASSISTANT)).id());
        attached = as(AS_ANNA, () -> attachmentService.upload(annas, "shot.png", "image/png", in("png"), Indexing.NONE)).file().id();
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_overseer_reads_an_attached_file_through_the_session_but_not_from_the_file_store() throws Exception {
        assertThat(as(AS_CAROL, () -> attachmentService.findFile(annas, attached))).get()
                .satisfies(file -> assertThat(file.name()).isEqualTo("shot.png"));
        assertThat(as(AS_CAROL, () -> content(annas, attached))).isEqualTo("png");
        assertThat(as(AS_CAROL, () -> files().find(attached))).isEmpty();
    }

    @Test
    void a_file_a_message_shows_is_read_through_the_session_too() throws Exception {
        StoredFile shown = as(AS_ANNA, () -> files().save("owl.png", "image/png", in("owl"), ANNA.value()));
        submit(new ContentPart.Image(new MediaSource.FileId(shown.id().value()), ContentPart.Image.Detail.AUTO,
                "owl.png"));

        assertThat(as(AS_CAROL, () -> content(annas, shown.id()))).isEqualTo("owl");
    }

    @Test
    void a_file_the_session_does_not_refer_to_is_not_reached_through_it() throws Exception {
        StoredFile other = as(AS_ANNA, () -> files().save("other.png", "image/png", in("x"), ANNA.value()));

        for (Scope reader : List.of(AS_ANNA, AS_CAROL)) {
            assertThat(as(reader, () -> attachmentService.findFile(annas, other.id()))).isEmpty();
            assertThatThrownBy(() -> as(reader, () -> content(annas, other.id())))
                    .isInstanceOf(NoSuchFileException.class);
        }
    }

    @Test
    void another_user_and_nobody_find_no_session() {
        for (Scope stranger : List.of(AS_BEN, AS_NOBODY)) {
            assertThatThrownBy(() -> as(stranger, () -> attachmentService.findFile(annas, attached)))
                    .isInstanceOf(NotFoundException.class).hasMessage("There is no session " + annas.value());
            assertThatThrownBy(() -> as(stranger, () -> content(annas, attached)))
                    .isInstanceOf(NotFoundException.class).hasMessage("There is no session " + annas.value());
        }
    }

    @Test
    void a_model_reads_the_file_of_the_session_it_answers_in_and_otherwise_only_the_callers_own() throws Exception {
        MediaReader reader = runtime.get(MediaReader.class);
        MediaSource.FileId file = new MediaSource.FileId(attached.value());

        assertThat(as(AS_CAROL, () -> reader.read(annas, file))).get()
                .satisfies(inline -> assertThat(decoded(inline)).isEqualTo("png"));
        assertThat(as(AS_CAROL, () -> reader.read(null, file))).isEmpty();
        assertThat(as(AS_ANNA, () -> reader.read(null, file))).isPresent();
        assertThat(as(AS_BEN, () -> reader.read(annas, file))).isEmpty();
    }

    private void submit(ContentPart part) throws Exception {
        TurnService turns = runtime.get(TurnService.class);
        TurnId turn = as(AS_ANNA, () -> turns.submit(TurnRequest.of(annas, List.of(part)), TurnListener.NOBODY));
        long deadline = System.currentTimeMillis() + 10_000;
        while (!as(AS_ANNA, () -> turns.findTurn(turn).orElseThrow().status().isFinal())) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    private String content(SessionId sessionId, FileId fileId) throws Exception {
        try (InputStream content = attachmentService.getContent(sessionId, fileId)) {
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String decoded(MediaSource.Inline inline) {
        return new String(Base64.getDecoder().decode(inline.base64Data()), StandardCharsets.UTF_8);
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
