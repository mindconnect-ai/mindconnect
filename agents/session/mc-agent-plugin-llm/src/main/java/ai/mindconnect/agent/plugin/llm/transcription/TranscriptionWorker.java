package ai.mindconnect.agent.plugin.llm.transcription;

import java.io.InputStream;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;

/**
 * What the task queue runs for one attempt at a transcription job: reads the stored recording, has the runtime's
 * speech-to-text gateway transcribe it, and keeps the transcript as the task's result, as JSON, so language and
 * duration survive with it. Whatever happens is published on the job's channel before it reaches the queue, so a
 * watcher learns of it without asking — the failure too, which the queue would otherwise only record.
 */
final class TranscriptionWorker {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionWorker.class);

    /** The payload key of the namespace the job was submitted in. */
    static final String NAMESPACE = "namespace";

    private final FileStore fileStore;
    private final PluginRegistry registry;
    private final TranscriptionChannel channel;
    private final ObjectMapper objectMapper;

    TranscriptionWorker(FileStore fileStore, PluginRegistry registry, TranscriptionChannel channel,
                             ObjectMapper objectMapper) {
        this.fileStore = fileStore;
        this.registry = registry;
        this.channel = channel;
        this.objectMapper = objectMapper;
    }

    TaskOutcome run(TaskContext ctx) throws Exception {
        String taskId = ctx.task().id();
        try {
            return scope().callIn(Scope.system(namespaceOf(ctx)), () -> transcribe(ctx));
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            channel.publish(taskId, TranscriptionEvent.failed(reason));
            log.warn("Transcription job {} failed on attempt {} of {}: {}",
                    taskId, ctx.task().attempt(), ctx.task().maxAttempts(), reason);
            throw e;
        }
    }

    private TaskOutcome transcribe(TaskContext ctx) throws Exception {
        String taskId = ctx.task().id();
        Map<String, Object> payload = ctx.task().payload();
        FileId fileId = FileId.of(string(payload, "fileId"));
        channel.publish(taskId, TranscriptionEvent.status("running"));

        LlmTranscriptionGateway speech = transcriptionGateway()
                .orElseThrow(() -> new IllegalStateException("This server has no speech-to-text gateway"));
        byte[] audio = recording(fileId);
        String configName = payload.get("configName") == null
                ? TranscriptionService.DEFAULT_CONFIG_NAME : string(payload, "configName");
        LlmTranscriptionGatewayRequest request = new LlmTranscriptionGatewayRequest(configName, audio,
                string(payload, "filename"), string(payload, "contentType"),
                string(payload, "language"), string(payload, "prompt"));
        // The transcript goes onto the channel as it forms, so a watcher reads along.
        LlmTranscriptionResult result = speech.transcribe(request,
                fragment -> channel.publish(taskId, TranscriptionEvent.delta(fragment)));

        channel.publish(taskId, TranscriptionEvent.completed(result.text(), result.language()));
        log.info("Transcription job {} done ({} characters)", taskId,
                result.text() == null ? 0 : result.text().length());
        return TaskOutcome.done(objectMapper.writeValueAsString(result));
    }

    /**
     * The namespace the job was submitted in. The whole job runs there as the system: the queue runs it for nobody,
     * and who asked was checked when it was queued.
     */
    private static Namespace namespaceOf(TaskContext ctx) {
        if (!(ctx.task().payload().get(NAMESPACE) instanceof String namespace)) {
            throw new IllegalStateException("Transcription job " + ctx.task().id() + " carries no namespace");
        }
        return new Namespace(namespace);
    }


    private byte[] recording(FileId fileId) throws Exception {
        if (fileStore.find(fileId).isEmpty()) {
            throw new IllegalStateException("The recording is gone from the file store: " + fileId);
        }
        try (InputStream content = fileStore.content(fileId)) {
            return content.readAllBytes();
        }
    }

    private ScopeSupplier scope() {
        return registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
    }

    private Optional<LlmTranscriptionGateway> transcriptionGateway() {
        return registry.find(LlmTranscriptionGateway.class);
    }

    private static String string(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
