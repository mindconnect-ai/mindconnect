package ai.mindconnect.agent.api.service.stream;

/**
 * Every frame of the turn stream ({@code POST /api/sessions/{id}/chat}) and of the session stream
 * ({@code GET /api/sessions/{id}/stream}): the event with its cursor and the turn it belongs to.
 *
 * @param sequence what a client hands back as {@code lastSequence} to the session stream to go on after this frame;
 *                 the same number on both streams for the same event. Absent on a frame that is no event of the
 *                 session — {@code attached}, {@code incomplete} — which a reattach does not replay.
 * @param turnId   the submitted turn the event belongs to, a sub-agent's event included; absent on {@code attached}
 * @param event    what happened, named by its {@code type}
 */
public record StreamFrame(Long sequence, String turnId, StreamEvent event) {

    /** A frame no reattach replays: it has no number. */
    public static StreamFrame unnumbered(String turnId, StreamEvent event) {
        return new StreamFrame(null, turnId, event);
    }
}
