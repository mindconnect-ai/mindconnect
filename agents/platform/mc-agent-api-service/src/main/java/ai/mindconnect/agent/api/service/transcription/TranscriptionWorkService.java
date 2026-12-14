package ai.mindconnect.agent.api.service.transcription;

import java.io.InputStream;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.gateway.domain.LlmTranscriptionGatewayRequest;
import ai.mindconnect.llm.gateway.port.in.LlmTranscriptionGateway;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.taskqueue.TaskContext;
import ai.mindconnect.taskqueue.TaskOutcome;

/**
 * What the task queue runs for one attempt at a transcription job: reads the stored recording, has the runtime's
 * speech-to-text gateway transcribe it, and keeps the transcript as the task's result, as JSON, so language and
 * duration survive with it. Whatever happens is published on the job's channel before it reaches the queue, so a
 * watcher learns of it without asking — the failure too, which the queue would otherwise only record.
 */
final class TranscriptionWorkService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionWorkService.class);

    private final FileStore fileStore;
    private final ManagementRuntime runtime;
    private final TranscriptionChannelService channels;
    private final ObjectMapper objectMapper;

    TranscriptionWorkService(FileStore fileStore, ManagementRuntime runtime, TranscriptionChannelService channels,
                             ObjectMapper objectMapper) {
        this.fileStore = fileStore;
        this.runtime = runtime;
        this.channels = channels;
        this.objectMapper = objectMapper;
    }

    TaskOutcome run(TaskContext ctx) throws Exception {
        String taskId = ctx.task().id();
        try {
            return transcribe(ctx);
        } catch (Exception e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            channels.publish(taskId, TranscriptionEvent.failed(reason));
            log.warn("Transcription job {} failed on attempt {} of {}: {}",
                    taskId, ctx.task().attempt(), ctx.task().maxAttempts(), reason);
            throw e;
        }
    }

    private TaskOutcome transcribe(TaskContext ctx) throws Exception {
        String taskId = ctx.task().id();
        Map<String, Object> payload = ctx.task().payload();
        FileId fileId = FileId.of(string(payload, "fileId"));
        channels.publish(taskId, TranscriptionEvent.status("running"));

        LlmTranscriptionGateway speech = transcriptionGateway()
                .orElseThrow(() -> new IllegalStateException("This server has no speech-to-text gateway"));
        byte[] audio = scope().callIn(Scope.system(scope().namespace()), () -> recording(fileId));
        String configName = payload.get("configName") == null
                ? TranscriptionJob.DEFAULT_CONFIG_NAME : string(payload, "configName");
        LlmTranscriptionGatewayRequest request = new LlmTranscriptionGatewayRequest(configName, audio,
                string(payload, "filename"), string(payload, "contentType"),
                string(payload, "language"), string(payload, "prompt"));
        // The transcript goes onto the channel as it forms, so a watcher reads along.
        LlmTranscriptionResult result = speech.transcribe(request,
                fragment -> channels.publish(taskId, TranscriptionEvent.delta(fragment)));

        channels.publish(taskId, TranscriptionEvent.completed(result.text(), result.language()));
        log.info("Transcription job {} done ({} characters)", taskId,
                result.text() == null ? 0 : result.text().length());
        return TaskOutcome.done(objectMapper.writeValueAsString(result));
    }

    /** Read as the system: the queue runs the job for nobody, and who asked was checked when it was queued. */
    private byte[] recording(FileId fileId) throws Exception {
        if (fileStore.find(fileId).isEmpty()) {
            throw new IllegalStateException("The recording is gone from the file store: " + fileId);
        }
        try (InputStream content = fileStore.content(fileId)) {
            return content.readAllBytes();
        }
    }

    private ScopeSupplier scope() {
        return runtime.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local);
    }

    private Optional<LlmTranscriptionGateway> transcriptionGateway() {
        return runtime.find(LlmTranscriptionGateway.class);
    }

    private static String string(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
