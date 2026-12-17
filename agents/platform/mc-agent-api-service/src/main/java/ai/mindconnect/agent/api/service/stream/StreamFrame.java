package ai.mindconnect.agent.api.service.stream;

/**
 * Every frame of every stream of the API: the turn stream ({@code POST /api/sessions/{id}/chat}), the session
 * stream ({@code GET /api/sessions/{id}/stream}), the user stream ({@code GET /api/users/{userId}/stream}) and a
 * transcription job's stream ({@code GET /api/transcriptions/{id}/stream}): the event with its cursor and the turn
 * it belongs to.
 *
 * @param sequence what a client hands back as {@code lastSequence} to go on after this frame; the same number on
 *                 the turn and the session stream for the same event. Absent on a frame no reattach replays —
 *                 {@code attached}, {@code incomplete}, every frame of the user stream.
 * @param turnId   the submitted turn the event belongs to, a sub-agent's event included; absent where there is none
 * @param event    what happened, named by its {@code type}: a {@link StreamEvent} of a session, a
 *                 {@link ai.mindconnect.agent.management.domain.ManagedSessionEvent} of the user stream, a
 *                 {@link ai.mindconnect.agent.api.service.transcription.TranscriptionFrame} of a job
 */
public record StreamFrame(Long sequence, String turnId, Object event) {

    /** A frame no reattach replays: it has no number. */
    public static StreamFrame unnumbered(String turnId, Object event) {
        return new StreamFrame(null, turnId, event);
    }
}
