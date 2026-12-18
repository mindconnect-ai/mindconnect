package ai.mindconnect.agent.api.service.transcription;

import java.time.Instant;

import ai.mindconnect.agent.plugin.llm.transcription.Transcription;


/**
 * A transcription job as the API answers with it, on submitting and on polling: its id and status,
 * where to fetch it again, where to watch it happen, and the recording it reads. Every URL is handed
 * over rather than assembled by the caller. Everything below {@link #status} that a job only has
 * later is filled once there is something to fill it with: the transcript on {@code completed}, the
 * reason on {@code failed}.
 *
 * @param id              the job's task id
 * @param status          queued, running, completed, failed or cancelled — a job waiting on others is queued
 * @param resultUrl       poll this for the status and, once done, the transcript
 * @param streamUrl       Server-Sent Events of this job
 * @param text            the transcript
 * @param language        the language the model detected, when it reports one
 * @param durationMillis  length of the recording, when the model reports it
 * @param error           why the job failed
 * @param code            {@code failed} beside the {@code error}, as the REST API names a failure of the server
 * @param fileId          the recording in the file store
 * @param fileUrl         that recording: {@code GET} for its metadata, {@code GET …/content} for the
 *                        bytes, {@code DELETE} when it has served its purpose. Nothing deletes it for you.
 * @param createdAt       when the job was submitted
 * @param endedAt         when it ended
 */
public record TranscriptionJob(
        String id,
        String status,
        String resultUrl,
        String streamUrl,
        String text,
        String language,
        Long durationMillis,
        int inputTokens,
        int outputTokens,
        String error,
        String code,
        String fileId,
        String fileUrl,
        Instant createdAt,
        Instant endedAt
) {

    /** The job as the runtime has it, with where to fetch and watch it and its recording. */
    public static TranscriptionJob of(Transcription job) {
        return new TranscriptionJob(job.id(), wireStatus(job.status()), resultUrl(job.id()), streamUrl(job.id()),
                job.text(), job.language(),
                job.durationSeconds() == null ? null : Math.round(job.durationSeconds() * 1000),
                job.inputTokens(), job.outputTokens(), job.error(), job.error() == null ? null : TranscriptionFrame.FAILED,
                job.fileId(), fileUrl(job.fileId()),
                job.submittedAt(), job.endedAt());
    }

    public static String resultUrl(String id) {
        return "/api/transcriptions/" + id;
    }

    public static String streamUrl(String id) {
        return resultUrl(id) + "/stream";
    }

    /** The status a client sees: a job suspended until other tasks end is still queued to it. */
    public static String wireStatus(String status) {
        return "suspended".equals(status) ? "queued" : status;
    }

    /** Where a stored recording is fetched, and deleted. */
    public static String fileUrl(String fileId) {
        return fileId == null ? null : "/api/files/" + fileId;
    }
}
