package ai.mindconnect.agent.plugin.llm.transcription;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.ObjLongConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.channel.Subscription;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskQueueException;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskSubmission;

/**
 * The {@link TranscriptionService} on the runtime's task queue and file store: the audio goes to the file store, not
 * into the task's payload — a recording is megabytes, and a second attempt reads the same file. The queue runs a
 * {@link TranscriptionWorker}, once {@link #registerWorker} taught it the task type; a job's events go through
 * {@link TranscriptionChannel}. Checks no access: the access plugin decorates it.
 */
public final class DefaultTranscriptionService implements TranscriptionService {

    /** The task type the worker is registered for. */
    public static final String TYPE = "transcription";

    private static final Logger log = LoggerFactory.getLogger(DefaultTranscriptionService.class);

    /** Attempts per job. A retry is a paid provider call, so this is low on purpose: it covers a hiccup, not an outage. */
    private static final int MAX_ATTEMPTS = 3;

    private static final Duration MAX_WAIT = Duration.ofSeconds(60);

    private final TaskQueue queue;
    private final FileStore fileStore;
    private final ScopeSupplier scope;
    private final TranscriptionChannel channel = new TranscriptionChannel();
    private final TranscriptionWorker worker;
    private final TranscriptionRecordReader reader;

    /** @param registry where the worker finds the speech-to-text gateway and the scope, at each run */
    public DefaultTranscriptionService(TaskQueue queue, FileStore fileStore, ScopeSupplier scope,
                                       ObjectMapper objectMapper, PluginRegistry registry) {
        this.queue = queue;
        this.fileStore = fileStore;
        this.scope = scope;
        this.worker = new TranscriptionWorker(fileStore, registry, channel, objectMapper);
        this.reader = new TranscriptionRecordReader(objectMapper);
    }

    /** Teaches the queue what a transcription task is. Idempotent per queue. */
    public void registerWorker() {
        if (queue.hasRegisteredType(TYPE)) return;
        queue.register(TYPE, worker::run);
    }

    @Override
    public Transcription submit(TranscriptionSubmission submission) throws IOException {
        Scope submitter = scope.get();
        UserId requester = submitter.userIfAny()
                .orElseThrow(() -> new IllegalStateException("A transcription needs a user to store the recording for"));
        StoredFile stored;
        try (InputStream content = new ByteArrayInputStream(submission.audio())) {
            stored = fileStore.save(submission.filename(), submission.contentType(), content, requester.value());
        }
        // The id is ours before the queue has it, so "queued" is on the channel before a worker can publish "running".
        String taskId = "task_" + UUID.randomUUID();
        channel.publish(taskId, TranscriptionEvent.status("queued"));
        queue.submit(TaskSubmission.of(TYPE, payloadOf(submission, stored, requester, submitter.namespace())).withId(taskId)
                .withMaxAttempts(MAX_ATTEMPTS));
        log.info("Transcription job {} queued ({} bytes, file {})", taskId, submission.audio().length, stored.id());
        return Transcription.queued(taskId, stored.id().value(), requester);
    }

    /** What the worker reads: a config only where one was named, so the worker's default applies otherwise. */
    private static Map<String, Object> payloadOf(TranscriptionSubmission submission, StoredFile stored,
                                                 UserId requester, Namespace namespace) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("fileId", stored.id().value());
        payload.put("filename", submission.filename());
        if (submission.contentType() != null) payload.put("contentType", submission.contentType());
        if (submission.configName() != null) payload.put("configName", submission.configName());
        if (submission.language() != null) payload.put("language", submission.language());
        if (submission.prompt() != null) payload.put("prompt", submission.prompt());
        payload.put("userId", requester.value());
        payload.put(TranscriptionWorker.NAMESPACE, namespace.value());
        return payload;
    }

    @Override
    public Optional<Transcription> findTranscription(String id, Duration wait) {
        Optional<TaskRecord> found = wait.isZero() ? queue.get(id)
                : await(id, wait.compareTo(MAX_WAIT) > 0 ? MAX_WAIT : wait);
        return found.filter(DefaultTranscriptionService::isTranscription).map(reader::asTranscription);
    }

    @Override
    public Optional<Subscription> listen(String id, long afterSeq, ObjLongConsumer<TranscriptionEvent> listener) {
        Optional<TaskRecord> found = queue.get(id).filter(DefaultTranscriptionService::isTranscription);
        if (found.isEmpty()) return Optional.empty();
        if (TranscriptionRecordReader.hasEnded(found.get())) {
            listener.accept(reader.asEvent(found.get()), 0);
            return Optional.of(() -> { });
        }
        return Optional.of(channel.subscribe(id, afterSeq, listener));
    }

    /** The queue's timeout is caught: only an id nobody knows comes back empty. */
    private Optional<TaskRecord> await(String id, Duration timeout) {
        if (queue.get(id).isEmpty()) return Optional.empty();
        try {
            return Optional.ofNullable(queue.await(id, timeout));
        } catch (TaskQueueException e) {
            return queue.get(id);
        }
    }

    private static boolean isTranscription(TaskRecord task) {
        return TYPE.equals(task.type());
    }
}
