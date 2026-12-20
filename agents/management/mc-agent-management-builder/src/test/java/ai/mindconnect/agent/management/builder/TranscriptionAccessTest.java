package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.llm.transcription.Transcription;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionPlugin;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionService;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionSubmission;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.Plugin;

/**
 * Transcription jobs on a built runtime with the access plugin: Anna's job is hers to read and watch; Ben, another
 * user, finds neither, as for an id nobody knows; the system reads it; nobody does not, and may not submit.
 */
class TranscriptionAccessTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId CAROL = UserId.of("carol@acme.example");
    private static final UserId ANNA = UserId.of("anna@acme.example");
    private static final UserId BEN = UserId.of("ben@acme.example");
    private static final Scope AS_ANNA = Scope.of(ACME, ANNA);
    private static final Scope AS_BEN = Scope.of(ACME, BEN);
    private static final Scope AS_SYSTEM = Scope.system(ACME);
    private static final Scope AS_NOBODY = Scope.of(ACME);

    @TempDir
    Path data;

    private LocalManagementRuntime runtime;
    private TranscriptionService transcriptions;

    @BeforeEach
    void setUp() {
        LlmTranscriptionGateway heard = request -> new LlmTranscriptionResult("what was said", "english", 1.0, 1, 1,
                null);
        runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer("ok"))
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .plugin(Plugin.of("speech", registry -> {
                    registry.provide(FileStore.class, MapFileStore::new);
                    registry.provide(LlmTranscriptionGateway.class, () -> heard);
                }), new TranscriptionPlugin())
                .build();
        NamespaceService namespaces = runtime.namespaceService();
        namespaces.create(ACME.value(), "Acme", CAROL);
        for (UserId user : new UserId[] {ANNA, BEN}) {
            namespaces.invite(ACME, CAROL, namespaces.actor(user).address().orElseThrow(), NamespaceRole.USER);
        }
        transcriptions = runtime.get(TranscriptionService.class);
    }

    @AfterEach
    void tearDown() {
        runtime.close();
    }

    @Test
    void the_requester_and_the_system_read_the_job_another_user_and_nobody_find_nothing() throws Exception {
        String id = as(AS_ANNA, () -> transcriptions.submit(TranscriptionSubmission.of(
                "audio".getBytes(StandardCharsets.UTF_8), "speech.webm"))).id();
        Transcription done = as(AS_ANNA, () -> transcriptions.findTranscription(id, Duration.ofSeconds(10)))
                .orElseThrow();
        assertThat(done.status()).isEqualTo("completed");
        assertThat(done.text()).isEqualTo("what was said");
        assertThat(as(AS_ANNA, () -> transcriptions.listen(id, 0, (event, sequence) -> { }))).isPresent();

        for (UserId stranger : new UserId[] {BEN, null}) {
            Scope scope = stranger == null ? AS_NOBODY : AS_BEN;
            assertThat(as(scope, () -> transcriptions.findTranscription(id, Duration.ZERO))).isEmpty();
            assertThat(as(scope, () -> transcriptions.listen(id, 0, (event, sequence) -> { }))).isEmpty();
        }
        assertThat(as(AS_SYSTEM, () -> transcriptions.findTranscription(id, Duration.ZERO))).isPresent();
    }

    @Test
    void nobody_may_not_submit() {
        assertThatThrownBy(() -> as(AS_NOBODY, () -> transcriptions.submit(TranscriptionSubmission.of(
                "audio".getBytes(StandardCharsets.UTF_8), "speech.webm"))))
                .isInstanceOfAny(IllegalStateException.class,
                        ai.mindconnect.agent.access.domain.AccessDeniedException.class);
    }

    private <T> T as(Scope scope, Callable<T> body) throws Exception {
        return runtime.scopeSupplier().callIn(scope, body);
    }
}
