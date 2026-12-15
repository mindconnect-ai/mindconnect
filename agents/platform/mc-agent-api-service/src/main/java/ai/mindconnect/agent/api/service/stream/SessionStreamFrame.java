package ai.mindconnect.agent.api.service.stream;

/**
 * One element of the session stream ({@code GET /api/sessions/{id}/stream}):
 * the wire event wrapped with its cursor and turn coordinates. {@code sequence}
 * is what a client hands back as {@code lastSequence} on reconnect; {@code
 * turnId}/{@code run} let it filter one turn out of the shared stream.
 */
public record SessionStreamFrame(long sequence, String turnId, int run, TurnFrame event) {
}
