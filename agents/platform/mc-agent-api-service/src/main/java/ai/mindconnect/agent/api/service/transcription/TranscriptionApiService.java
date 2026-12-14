package ai.mindconnect.agent.api.service.transcription;

import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessAction;
import java.util.Objects;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskQueueException;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * Transcription as a job: the recording is stored, a task is queued, and the
 * caller gets an id to come back with.
 *
 * <p>A task and not a straight call: a long recording outlasts a connection,
 * and the queue retries and survives a restart.
 *
 * <p>The audio goes to the {@link FileStore}, not into the task's payload: a
 * recording is megabytes, and a second attempt reads the same file. The
 * recording stays there afterwards; nothing here deletes it. The queue runs a
 * {@link TranscriptionWorkService}; a job's events go through {@link TranscriptionChannelService}.
 *
 * <p>Only the requester reads a job — an id is a name, not a permission. A job
 * without a recorded requester, submitted on nobody's behalf, stays readable by
 * whoever can reach it.
 */
public class TranscriptionApiService {

    /** The task type this service registers a worker for. */
    public static final String TYPE = "transcription";

    private static final Logger log = LoggerFactory.getLogger(TranscriptionApiService.class);

    /**
     * Attempts per job. A retry is a paid provider call, so this is low on
     * purpose: it covers a hiccup, not an outage.
     */
    private static final int MAX_ATTEMPTS = 3;

    private static final Duration MAX_WAIT = Duration.ofSeconds(60);

    private final TaskQueue queue;
    private final FileStore fileStore;
    private final ManagementRuntime runtime;
    private final TranscriptionChannelService channels = new TranscriptionChannelService();
    private final TranscriptionWorkService worker;
    private final TranscriptionRecordService reader;

    public TranscriptionApiService(TaskQueue queue, FileStore fileStore, ManagementRuntime runtime,
                                   ObjectMapper objectMapper) {
        this.queue = queue;
        this.fileStore = fileStore;
        this.runtime = runtime;
        this.worker = new TranscriptionWorkService(fileStore, runtime, channels, objectMapper);
        this.reader = new TranscriptionRecordService(objectMapper);
    }

    /** Teaches the queue what a transcription task is, once the service is made. Idempotent per queue. */
    public void start() {
        if (queue.hasRegisteredType(TYPE)) return;
        queue.register(TYPE, worker::run);
    }

    /**
     * Stores the recording and queues its transcription, with the LLM config the submission names or the default
     * one ({@link TranscriptionJob#DEFAULT_CONFIG_NAME}).
     *
     * @return the queued task and the stored recording
     * @throws ai.mindconnect.agent.access.domain.AccessDeniedException where the requester may not use that config
     */
    public Job submit(Submission submission) throws IOException {
        String configName = Optional.ofNullable(submission.configName()).orElse(TranscriptionJob.DEFAULT_CONFIG_NAME);
        runtime.current().accessGuard().require(AccessAction.USE, AccessResource.LlmConfig.of(configName));
        StoredFile stored;
        try (InputStream content = new ByteArrayInputStream(submission.audio())) {
            stored = fileStore.save(submission.filename(), submission.contentType(), content,
                    submission.requester().value());
        }
        // The id is ours before the queue has it, so "queued" is on the
        // channel before a worker can publish "running".
        String taskId = "task_" + UUID.randomUUID();
        channels.publish(taskId, TranscriptionEvent.status("queued"));
        queue.submit(TaskSubmission.of(TYPE, payloadOf(submission, stored)).withId(taskId)
                .withMaxAttempts(MAX_ATTEMPTS));
        log.info("Transcription job {} queued ({} bytes, file {})", taskId, submission.audio().length, stored.id());
        return new Job(taskId, stored.id().value());
    }

    /** What the worker reads: a config only where one was named, so the worker's default applies otherwise. */
    private static Map<String, Object> payloadOf(Submission submission, StoredFile stored) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fileId", stored.id().value());
        payload.put("filename", submission.filename());
        if (submission.contentType() != null) payload.put("contentType", submission.contentType());
        if (submission.configName() != null) payload.put("configName", submission.configName());
        if (submission.language() != null) payload.put("language", submission.language());
        if (submission.prompt() != null) payload.put("prompt", submission.prompt());
        payload.put("userId", submission.requester().value());
        return payload;
    }

    /** A queued job: the task to follow, and the recording it reads. */
    public record Job(String taskId, String fileId) { }

    /**
     * A recording to transcribe, and how; only the audio, its file name and who asks are required.
     *
     * <pre>{@code
     * jobs.submit(Submission.of(audio, "speech.webm", caller)
     *         .withContentType("audio/webm").withLanguage("en"));
     * }</pre>
     *
     * @param audio       the recording
     * @param filename    what it is stored as
     * @param contentType its media type, or {@code null} when unknown
     * @param configName  the LLM config to transcribe with, or {@code null} for
     *                    the default name — an alias is followed
     * @param language    the spoken language, or {@code null} to let the model tell
     * @param prompt      words the model should expect, or {@code null}
     * @param requester   who asked: recorded on the job for the owner check and
     *                    as the creator of the stored recording
     */
    public record Submission(byte[] audio, String filename, String contentType, String configName,
                             String language, String prompt, UserId requester) {

        /** What a recording without a name of its own is stored as. */
        public static final String DEFAULT_FILENAME = "recording.webm";

        public Submission {
            Objects.requireNonNull(requester, "requester");
        }

        /**
         * A submission of {@code audio} for {@code requester}, stored as {@code filename} or, without one, as
         * {@link #DEFAULT_FILENAME}, with nothing else said.
         */
        public static Submission of(byte[] audio, String filename, UserId requester) {
            return new Submission(audio, filename == null ? DEFAULT_FILENAME : filename, null, null, null, null,
                    requester);
        }

        public Submission withContentType(String contentType) {
            return new Submission(audio, filename, contentType, configName, language, prompt, requester);
        }

        public Submission withConfigName(String configName) {
            return new Submission(audio, filename, contentType, configName, language, prompt, requester);
        }

        public Submission withLanguage(String language) {
            return new Submission(audio, filename, contentType, configName, language, prompt, requester);
        }

        public Submission withPrompt(String prompt) {
            return new Submission(audio, filename, contentType, configName, language, prompt, requester);
        }
    }

    /**
     * The job as {@code caller} may read it, with its transcript once it is done, after the job has ended or
     * {@code wait} — at most 60 seconds — has passed; still running is an answer too. Zero answers at once.
     *
     * @return empty for an id nobody knows and for a job of somebody else
     */
    public Optional<TranscriptionJob> result(String taskId, Duration wait, UserId caller) {
        Optional<TaskRecord> found = wait.isZero() ? queue.get(taskId)
                : await(taskId, wait.compareTo(MAX_WAIT) > 0 ? MAX_WAIT : wait);
        return found.filter(task -> mayRead(task, caller)).map(reader::asJob);
    }

    /**
     * Hands {@code consumer} the job's events after {@code afterSeq}, from the buffer first, then live, until the
     * subscription is closed: a job that has ended as one event from its record, as nothing more will come. Each
     * event's sequence number is the cursor for the next watch, so a dropped connection resumes without a gap.
     *
     * @return empty for an id nobody knows and for a job of somebody else
     */
    public Optional<Subscription> events(String taskId, long afterSeq, UserId caller,
                                        Consumer<TranscriptionEvent> consumer) {
        Optional<TaskRecord> found = queue.get(taskId).filter(task -> mayRead(task, caller));
        if (found.isEmpty()) return Optional.empty();
        if (TranscriptionRecordService.hasEnded(found.get())) {
            consumer.accept(reader.asEvent(found.get()));
            return Optional.of(() -> { });
        }
        return Optional.of(channels.subscribe(taskId, afterSeq, consumer));
    }

    /** The queue's timeout is caught: only an id nobody knows comes back empty. */
    private Optional<TaskRecord> await(String taskId, Duration timeout) {
        if (queue.get(taskId).isEmpty()) return Optional.empty();
        try {
            return Optional.ofNullable(queue.await(taskId, timeout));
        } catch (TaskQueueException e) {
            return queue.get(taskId);
        }
    }

    private static boolean mayRead(TaskRecord task, UserId caller) {
        return TranscriptionRecordService.requesterOf(task).map(caller::equals).orElse(true);
    }
}
