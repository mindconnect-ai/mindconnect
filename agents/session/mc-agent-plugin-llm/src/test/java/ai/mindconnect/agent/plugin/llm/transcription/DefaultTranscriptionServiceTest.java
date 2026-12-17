package ai.mindconnect.agent.plugin.llm.transcription;


import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.channel.Subscription;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A transcription as a queued job: the recording travels through the file
 * store rather than the payload, the transcript comes back as the task's
 * result, and the job's channel carries what happened. Who may read a job is
 * the access plugin's to decide, not this service's.
 */
class DefaultTranscriptionServiceTest {

    private static final byte[] AUDIO = "pretend this is opus".getBytes(StandardCharsets.UTF_8);
    private static final Scope ALICE = Scope.of(Namespace.DEFAULT, UserId.of("alice"));

    private final ThreadBoundScopeSupplier scope = ScopeSupplier.withHome(ALICE);
    private LocalTaskQueue queue;
    private StubFileStore files;
    private DefaultTranscriptionService service;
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
        registry.provide(ScopeSupplier.class, () -> scope);
        service = new DefaultTranscriptionService(queue, files, scope, new ObjectMapper(), registry);
        service.registerWorker();
    }

    @AfterEach
    void tearDown() {
        queue.close();
    }

    @Test
    void theRecordingGoesToTheStoreAndItsIdIntoThePayload() throws Exception {
        Transcription job = submit();

        TaskRecord task = queue.get(job.id()).orElseThrow();
        assertThat(job.fileId()).isEqualTo(task.payload().get("fileId"));
        assertThat(task.payload()).containsEntry("filename", "speech.webm").containsEntry("userId", "alice");
        assertThat(task.payload().values()).noneMatch(v -> v instanceof byte[]);
        assertThat(files.find(FileId.of(job.fileId()))).get().extracting(StoredFile::creator).isEqualTo("alice");
    }

    @Test
    void theTranscriptComesBackAsTheJobsResult() throws Exception {
        String taskId = service.submit(TranscriptionSubmission.of(AUDIO, "speech.webm")
                .withContentType("audio/webm").withLanguage("en").withPrompt("Mindconnect")).id();
        queue.await(taskId, Duration.ofSeconds(5));

        Transcription done = service.findTranscription(taskId, Duration.ZERO).orElseThrow();

        assertThat(done.status()).isEqualTo("completed");
        assertThat(done.text()).isEqualTo("what was said");
        assertThat(done.language()).isEqualTo("english");
        assertThat(usedConfig.get()).isEqualTo(TranscriptionService.DEFAULT_CONFIG_NAME);
    }

    @Test
    void aNamedConfigIsPassedThrough() throws Exception {
        String taskId = service.submit(TranscriptionSubmission.of(AUDIO, "speech.webm")
                .withContentType("audio/webm").withConfigName("whisper-local")).id();

        queue.await(taskId, Duration.ofSeconds(5));

        assertThat(usedConfig.get()).isEqualTo("whisper-local");
    }

    @Test
    void aJobThatFailsKeepsItsRecording() throws Exception {
        gateway = request -> {
            throw new IllegalStateException("provider is down");
        };

        Transcription job = submit();
        TaskRecord done = queue.await(job.id(), Duration.ofSeconds(10));

        assertThat(done.status()).isEqualTo(TaskStatus.FAILED);
        assertThat(done.failure().message()).contains("provider is down");
        assertThat(files.find(FileId.of(job.fileId()))).isPresent();
    }

    @Test
    void theEventsCarryTheRunFromQueuedToTheTranscript() throws Exception {
        List<TranscriptionEvent> seen = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        String taskId = submit().id();

        assertThat(service.listen(taskId, 0, (event, sequence) -> {
            seen.add(event);
            if ("completed".equals(event.status())) finished.countDown();
        })).isPresent();

        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(seen).extracting(TranscriptionEvent::status).endsWith("completed");
    }

    @Test
    void aListenerThatComesBackAfterTheSequenceItSawMissesNothingAndGetsNothingTwice() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        gateway = request -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return new LlmTranscriptionResult("at last", null, null, 0, 0, null);
        };
        String taskId = submit().id();
        AtomicLong lastSequence = new AtomicLong();
        CountDownLatch running = new CountDownLatch(1);
        Subscription first = service.listen(taskId, 0, (event, sequence) -> {
            lastSequence.set(sequence);
            if ("running".equals(event.status())) running.countDown();
        }).orElseThrow();
        assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
        first.close();

        List<Long> resumed = new CopyOnWriteArrayList<>();
        List<String> statuses = new CopyOnWriteArrayList<>();
        CountDownLatch finished = new CountDownLatch(1);
        service.listen(taskId, lastSequence.get(), (event, sequence) -> {
            resumed.add(sequence);
            statuses.add(event.status());
            if (event.ended()) finished.countDown();
        }).orElseThrow();
        release.countDown();

        assertThat(finished.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(lastSequence.get()).isPositive();
        assertThat(resumed).allSatisfy(sequence -> assertThat(sequence).isGreaterThan(lastSequence.get()));
        assertThat(statuses).doesNotContain("queued", "running").endsWith("completed");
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
        String taskId = submit().id();

        Optional<Transcription> waited = service.findTranscription(taskId, Duration.ofMillis(200));

        assertThat(waited).isPresent();
        assertThat(waited.get().status()).isNotEqualTo("completed");
        release.countDown();
        queue.await(taskId, Duration.ofSeconds(5));
    }

    @Test
    void anUnknownJobIsEmpty() {
        assertThat(service.findTranscription("task_nobody", Duration.ofMillis(50))).isEmpty();
        assertThat(service.listen("task_nobody", 0, (event, sequence) -> { })).isEmpty();
    }

    @Test
    void theJobNamesItsRequester() throws Exception {
        String taskId = submit().id();
        queue.await(taskId, Duration.ofSeconds(5));

        assertThat(service.findTranscription(taskId, Duration.ZERO)).get().extracting(Transcription::requester)
                .isEqualTo(Optional.of(UserId.of("alice")));
    }

    @Test
    void anotherTaskIsNoTranscription() {
        queue.register("other", context -> ai.mindconnect.taskqueue.TaskOutcome.done("x"));
        String other = queue.submit(ai.mindconnect.taskqueue.TaskSubmission.of("other", Map.of()));

        assertThat(service.findTranscription(other, Duration.ZERO)).isEmpty();
        assertThat(service.listen(other, 0, (event, sequence) -> { })).isEmpty();
    }

    @Test
    void aScopeWithoutAUserMayNotSubmit() {
        assertThatThrownBy(() -> scope.callIn(Scope.system(Namespace.DEFAULT), this::submit))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void onAStrictServerTheJobReadsTheRecordingInTheNamespaceItWasSubmittedIn() throws Exception {
        ThreadBoundScopeSupplier strict = ScopeSupplier.strict();
        AtomicReference<Scope> readIn = new AtomicReference<>();
        StubFileStore watched = new StubFileStore() {
            @Override
            public InputStream content(FileId id) {
                readIn.set(strict.get());
                return super.content(id);
            }
        };
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(LlmTranscriptionGateway.class, () -> request -> gateway.transcribe(request));
        registry.provide(ScopeSupplier.class, () -> strict);
        LocalTaskQueue strictQueue = new LocalTaskQueue(new InMemoryTaskStore());
        try {
            var onStrict = new DefaultTranscriptionService(strictQueue, watched, strict, new ObjectMapper(), registry);
            onStrict.registerWorker();
            Namespace acme = new Namespace("acme");
            String taskId = strict.callIn(Scope.of(acme, UserId.of("alice")), () -> onStrict.submit(
                    TranscriptionSubmission.of(AUDIO, "speech.webm").withContentType("audio/webm")).id());

            TaskRecord done = strictQueue.await(taskId, Duration.ofSeconds(10));

            assertThat(done.status()).isEqualTo(TaskStatus.COMPLETED);
            assertThat(readIn.get()).isEqualTo(Scope.system(acme));
        } finally {
            strictQueue.close();
        }
    }

    private Transcription submit() throws IOException {
        return service.submit(TranscriptionSubmission.of(AUDIO, "speech.webm").withContentType("audio/webm"));
    }

    // ── Stubs ──────────────────────────────────────────────────────────────

    /** Enough of a file store to hold bytes and hand them back. */
    private static class StubFileStore implements FileStore {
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
