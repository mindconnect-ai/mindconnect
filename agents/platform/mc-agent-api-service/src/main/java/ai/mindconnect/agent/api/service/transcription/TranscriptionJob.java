package ai.mindconnect.agent.api.service.transcription;

import java.time.Instant;


/**
 * A transcription job as the API answers with it, on submitting and on polling: its id and status,
 * where to fetch it again, where to watch it happen, and the recording it reads. Every URL is handed
 * over rather than assembled by the caller. Everything below {@link #status} that a job only has
 * later is filled once there is something to fill it with: the transcript on {@code completed}, the
 * reason on {@code failed}.
 *
 * @param id              the job's task id
 * @param status          queued, running, completed, failed, cancelled or suspended
 * @param resultUrl       poll this for the status and, once done, the transcript
 * @param eventsUrl       Server-Sent Events of this job, from its channel
 * @param channelId       the channel the events are published on
 * @param text            the transcript
 * @param language        the language the model detected, when it reports one
 * @param durationSeconds length of the recording, when the model reports it
 * @param error           why the job failed
 * @param fileId          the recording in the file store
 * @param fileUrl         that recording: {@code GET} for its metadata, {@code GET …/content} for the
 *                        bytes, {@code DELETE} when it has served its purpose. Nothing deletes it for you.
 */
public record TranscriptionJob(
        String id,
        String status,
        String resultUrl,
        String eventsUrl,
        String channelId,
        String text,
        String language,
        Double durationSeconds,
        int inputTokens,
        int outputTokens,
        String error,
        String fileId,
        String fileUrl,
        Instant submittedAt,
        Instant endedAt
) {

    /**
     * The LLM config a job uses when the request names none. A name, not a
     * model: an alias of this name decides what actually serves.
     */
    public static final String DEFAULT_CONFIG_NAME = "speech-to-text";

    /** The job as it is answered on submitting: queued, nothing read yet. */
    public static TranscriptionJob queued(String id, String fileId) {
        return new TranscriptionJob(id, "queued", resultUrl(id), eventsUrl(id), channelId(id),
                null, null, null, 0, 0, null, fileId, fileUrl(fileId), null, null);
    }

    /** The channel a job publishes its events on, derived from its task id. */
    public static String channelId(String id) {
        return "transcription-" + id;
    }

    public static String resultUrl(String id) {
        return "/api/transcriptions/" + id;
    }

    public static String eventsUrl(String id) {
        return resultUrl(id) + "/events";
    }

    /** Where a stored recording is fetched, and deleted. */
    public static String fileUrl(String fileId) {
        return fileId == null ? null : "/api/files/" + fileId;
    }
}
