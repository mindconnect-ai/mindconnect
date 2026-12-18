package ai.mindconnect.agent.api.service.transcription;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.function.ObjLongConsumer;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionEvent;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionService;
import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionSubmission;
import ai.mindconnect.channel.Subscription;

/**
 * Transcription jobs as the REST API answers with them, one runtime call per endpoint: the runtime's
 * {@link TranscriptionService} queues and finds them and checks who may; a job the caller may not read is empty.
 */
public class TranscriptionApiService {

    private final ManagementRuntime runtime;

    public TranscriptionApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public TranscriptionJob submit(TranscriptionSubmission submission) throws IOException {
        return TranscriptionJob.of(transcriptions().submit(submission));
    }

    public Optional<TranscriptionJob> result(String taskId, Duration wait) {
        return transcriptions().findTranscription(taskId, wait).map(TranscriptionJob::of);
    }

    public Optional<Subscription> events(String taskId, long afterSeq, ObjLongConsumer<TranscriptionEvent> consumer) {
        return transcriptions().listen(taskId, afterSeq, consumer);
    }

    private TranscriptionService transcriptions() {
        return runtime.find(TranscriptionService.class).orElseThrow(() -> new NotConfiguredException("Transcription"));
    }
}
