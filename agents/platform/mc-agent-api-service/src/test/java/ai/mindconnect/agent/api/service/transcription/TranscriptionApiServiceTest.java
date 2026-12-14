package ai.mindconnect.agent.api.service.transcription;


import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A transcription as a queued job: the recording travels through the file
 * store rather than the payload, the transcript comes back as the task's
 * result, and the job's channel carries what happened.
 */
class TranscriptionApiServiceTest {

    private static final byte[] AUDIO = "pretend this is opus".getBytes(StandardCharsets.UTF_8);
    private static final Scope ALICE = Scope.of(Namespace.DEFAULT, UserId.of("alice"));
    private static final Scope BOB = Scope.of(Namespace.DEFAULT, UserId.of("bob"));

    private final ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(ALICE);
    private LocalTaskQueue queue;
    private StubFileStore files;
    private TranscriptionApiService service;
    private final AtomicReference<String> usedConfig = new AtomicReference<>();
    private volatile LlmTranscriptionGateway gateway;

    @BeforeEach
    void setUp() {
        queue = new LocalTaskQueue(new InMemoryTaskStore());
        files = new StubFileStore();
        gateway = request -> {
            usedConfig.set(request.configName());
            return new LlmTranscriptionResult("what was said", "english", 1.5, 3, 4, null);
        };
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(LlmTranscriptionGateway.class, () -> request -> gateway.transcribe(request));
        service = new TranscriptionApiService(queue, files, RegistryRuntime.over(registry), new ObjectMapper(), scope);
        service.start();
    }

    @AfterEach
    void tearDown() {
        queue.close();
    }

    @Test
    void theRecordingGoesToTheStoreAndItsIdIntoThePayload() throws Exception {
        TranscriptionApiService.Job job = submit();

        TaskRecord task = queue.get(job.taskId()).orElseThrow();
        assertThat(job.fileId()).isEqualTo(task.payload().get("fileId"));
        assertThat(task.payload()).containsEntry("filename", "speech.webm").containsEntry("userId", "alice");
        assertThat(task.payload().values()).noneMatch(v -> v instanceof byte[]);
        assertThat(files.find(FileId.of(job.fileId()))).get().extracting(StoredFile::creator).isEqualTo("alice");
    }

    @Test
    void theTranscriptComesBackAsTheJobsResult() throws Exception {
        String taskId = service.submit(TranscriptionApiService.Submission.of(AUDIO, "speech.webm")
                .withContentType("audio/webm").withLanguage("en").withPrompt("Mindconnect")).taskId();
        queue.await(taskId, Duration.ofSeconds(5));

        TranscriptionJob done = service.result(taskId, Duration.ZERO).orElseThrow();

        assertThat(done.status()).isEqualTo("completed");
        assertThat(done.text()).isEqualTo("what was said");
        assertThat(done.language()).isEqualTo("english");
        assertThat(usedConfig.get()).isEqualTo(TranscriptionJob.DEFAULT_CONFIG_NAME);
    }

    @Test
    void aNamedConfigIsPassedThrough() throws Exception {
        String taskId = service.submit(TranscriptionApiService.Submission.of(AUDIO, "speech.webm")
                .withContentType("audio/webm").withConfigName("whisper-local")).taskId();

        queue.await(taskId, Duration.ofSeconds(5));

        assertThat(usedConfig.get()).isEqualTo("whisper-local");
    }

    @Test
    void aJobThatFailsKeepsItsRecording() throws Exception {
        gateway = request -> {
            throw new IllegalStateException("provider is down");
        };

        TranscriptionApiService.Job job = submit();
        TaskRecord done = queue.await(job.taskId(), Duration.ofSeconds(10));

        assertThat(done.status()).isEqualTo(TaskStatus.FAILED);
        assertThat(done.failure().message()).contains("provider is down");
        assertThat(files.find(FileId.of(job.fileId()))).isPresent();
    }

    @Test
    void theEventsCarryTheRunFromQueuedToTheTranscript() throws Exception {
        List<TranscriptionEvent> seen = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        String taskId = submit().taskId();

        assertThat(service.events(taskId, 0, event -> {
            seen.add(event);
            if ("completed".equals(event.status())) finished.countDown();
        })).isPresent();

        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(seen).extracting(TranscriptionEvent::status).endsWith("completed");
    }

    @Test
    void aWaitShorterThanTheJobAnswersWithTheJobAsItStands() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        gateway = request -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new LlmTranscriptionResult("eventually", null, null, 0, 0, null);
        };
        String taskId = submit().taskId();

        Optional<TranscriptionJob> waited = service.result(taskId, Duration.ofMillis(200));

        assertThat(waited).isPresent();
        assertThat(waited.get().status()).isNotEqualTo("completed");
        release.countDown();
        queue.await(taskId, Duration.ofSeconds(5));
    }

    @Test
    void anUnknownJobIsEmpty() {
        assertThat(service.result("task_nobody", Duration.ofMillis(50))).isEmpty();
        assertThat(service.events("task_nobody", 0, event -> { })).isEmpty();
    }

    @Test
    void anotherUserNeitherReadsNorWatchesTheJob() throws Exception {
        String taskId = submit().taskId();
        queue.await(taskId, Duration.ofSeconds(5));

        assertThat(scope.runIn(BOB, () -> service.result(taskId, Duration.ZERO))).isEmpty();
        assertThat(scope.runIn(BOB, () -> service.events(taskId, 0, event -> { }))).isEmpty();
        assertThat(service.result(taskId, Duration.ZERO)).isPresent();
    }

    @Test
    void nobodyMayNotSubmit() {
        assertThatThrownBy(() -> scope.callIn(Scope.system(Namespace.DEFAULT), this::submit))
                .isInstanceOfSatisfying(RequestRefusedException.class,
                        e -> assertThat(e.reason()).isEqualTo(RequestRefusedException.Reason.UNAUTHENTICATED));
    }

    private TranscriptionApiService.Job submit() throws IOException {
        return service.submit(TranscriptionApiService.Submission.of(AUDIO, "speech.webm").withContentType("audio/webm"));
    }

    // ── Stubs ──────────────────────────────────────────────────────────────

    /** Enough of a file store to hold bytes and hand them back. */
    private static final class StubFileStore implements FileStore {
        private final Map<FileId, byte[]> stored = new LinkedHashMap<>();
        private final Map<FileId, StoredFile> meta = new LinkedHashMap<>();

        @Override
        public StoredFile save(String name, String contentType, InputStream content, String creator)
                throws IOException {
            FileId id = FileId.of("file-" + UUID.randomUUID());
            byte[] bytes = content.readAllBytes();
            stored.put(id, bytes);
            StoredFile file = new StoredFile(id, name, contentType, bytes.length, Instant.now(), creator);
            meta.put(id, file);
            return file;
        }

        @Override public Optional<StoredFile> find(FileId id) { return Optional.ofNullable(meta.get(id)); }

        @Override
        public InputStream content(FileId id) {
            return new ByteArrayInputStream(stored.get(id));
        }

        @Override
        public List<StoredFile> list() {
            return meta.values().stream().toList();
        }

        @Override
        public void delete(FileId id) {
            stored.remove(id);
            meta.remove(id);
        }
    }
}
