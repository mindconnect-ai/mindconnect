package ai.mindconnect.agent.api.service.transcription;

import ai.mindconnect.agent.plugin.llm.transcription.TranscriptionEvent;

/**
 * What happened to a transcription job, as its stream ({@code GET /api/transcriptions/{id}/stream}) carries it in a
 * frame's {@code event}: named by its {@code type} — {@code queued}, {@code running}, {@code delta},
 * {@code completed}, {@code failed} or {@code cancelled}, a job waiting on other tasks being {@code queued} — with the
 * fragment or the whole transcript as {@code text}, the detected {@code language}, and on {@code failed} the
 * {@code error} with its {@code code}, as the REST API refuses.
 */
public record TranscriptionFrame(String type, String text, String language, String error, String code) {

    /** The code of a {@code failed} frame, as the REST API names a failure of the server. */
    public static final String FAILED = "failed";

    public static TranscriptionFrame of(TranscriptionEvent event) {
        return new TranscriptionFrame(TranscriptionJob.wireStatus(event.status()), event.text(), event.language(),
                event.error(), event.error() == null ? null : FAILED);
    }
}
