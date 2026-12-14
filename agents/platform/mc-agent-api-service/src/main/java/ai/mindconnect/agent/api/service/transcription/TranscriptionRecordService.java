package ai.mindconnect.agent.api.service.transcription;

import java.util.Locale;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.llm.model.domain.LlmTranscriptionResult;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * Reads a transcription job out of its task's record: who asked, which recording, the transcript once it is done, and
 * the job as the API shows it or as one event for a client that attached late.
 */
final class TranscriptionRecordService {

    private static final Logger log = LoggerFactory.getLogger(TranscriptionRecordService.class);

    private final ObjectMapper objectMapper;

    TranscriptionRecordService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** Parsed back out of the task's result; empty until the job has completed. */
    Optional<LlmTranscriptionResult> resultOf(TaskRecord task) {
        if (task.status() != TaskStatus.COMPLETED || task.result() == null) return Optional.empty();
        try {
            return Optional.of(objectMapper.readValue(task.result(), LlmTranscriptionResult.class));
        } catch (Exception e) {
            log.warn("Transcription job {} has an unreadable result: {}", task.id(), e.toString());
            return Optional.empty();
        }
    }

    /** The id the recording has in the file store. */
    static Optional<String> recordingOf(TaskRecord task) {
        return Optional.ofNullable(task.payload().get("fileId")).map(String::valueOf);
    }

    /** Empty for a job submitted on nobody's behalf. */
    static Optional<UserId> requesterOf(TaskRecord task) {
        return Optional.ofNullable(task.payload().get("userId")).map(String::valueOf).map(UserId::of);
    }

    static boolean hasEnded(TaskRecord task) {
        TaskStatus status = task.status();
        return status == TaskStatus.COMPLETED || status == TaskStatus.FAILED || status == TaskStatus.CANCELLED;
    }

    TranscriptionJob asJob(TaskRecord task) {
        Optional<LlmTranscriptionResult> result = resultOf(task);
        return new TranscriptionJob(
                task.id(),
                task.status().name().toLowerCase(Locale.ROOT),
                TranscriptionJob.resultUrl(task.id()),
                TranscriptionJob.eventsUrl(task.id()),
                TranscriptionJob.channelId(task.id()),
                result.map(LlmTranscriptionResult::text).orElse(null),
                result.map(LlmTranscriptionResult::language).orElse(null),
                result.map(LlmTranscriptionResult::durationSeconds).orElse(null),
                result.map(LlmTranscriptionResult::inputTokens).orElse(0),
                result.map(LlmTranscriptionResult::outputTokens).orElse(0),
                task.failure() == null ? null : task.failure().message(),
                recordingOf(task).orElse(null),
                recordingOf(task).map(TranscriptionJob::fileUrl).orElse(null),
                task.submittedAt(),
                task.endedAt());
    }

    /** The job's current state as one event, for a client that attached late. */
    TranscriptionEvent asEvent(TaskRecord task) {
        String status = task.status().name().toLowerCase(Locale.ROOT);
        if (task.status() == TaskStatus.COMPLETED) {
            return resultOf(task).map(result -> TranscriptionEvent.completed(result.text(), result.language()))
                    .orElseGet(() -> TranscriptionEvent.status(status));
        }
        if (task.status() == TaskStatus.FAILED) {
            return TranscriptionEvent.failed(task.failure() == null ? "The job failed" : task.failure().message());
        }
        return TranscriptionEvent.status(status);
    }
}
