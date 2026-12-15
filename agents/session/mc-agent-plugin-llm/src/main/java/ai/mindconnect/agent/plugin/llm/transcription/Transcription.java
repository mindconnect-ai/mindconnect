package ai.mindconnect.agent.plugin.llm.transcription;

import java.time.Instant;
import java.util.Optional;

import ai.mindconnect.agent.UserId;

/**
 * A transcription job as it stands: what a job only has later is filled once there is something to fill it with —
 * the transcript on {@code completed}, the reason on {@code failed}.
 *
 * @param id              the job's task id
 * @param status          queued, running, completed, failed, cancelled or suspended
 * @param text            the transcript
 * @param language        the language the model detected, when it reports one
 * @param durationSeconds length of the recording, when the model reports it
 * @param error           why the job failed
 * @param fileId          the recording in the file store
 * @param requester       who asked; empty for a job submitted on nobody's behalf
 */
public record Transcription(
        String id,
        String status,
        String text,
        String language,
        Double durationSeconds,
        int inputTokens,
        int outputTokens,
        String error,
        String fileId,
        Optional<UserId> requester,
        Instant submittedAt,
        Instant endedAt
) {

    /** The job as it is answered on submitting: queued, nothing read yet. */
    public static Transcription queued(String id, String fileId, UserId requester) {
        return new Transcription(id, "queued", null, null, null, 0, 0, null, fileId, Optional.of(requester), null,
                null);
    }

    /** The channel a job publishes its events on, derived from its id. */
    public static String channelId(String id) {
        return "transcription-" + id;
    }
}
