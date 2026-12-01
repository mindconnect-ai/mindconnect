package ai.mindconnect.agent.loop.domain;

/**
 * A turn failed: thrown where a question asked in one call cannot be answered because the turn
 * broke off — and by whatever under the turn knows what went wrong, such as a model gateway that
 * was refused for a rate limit, so the turn records the kind. The {@link #failure} says what, in a
 * form a caller can act on.
 *
 * <p>One of the {@link TurnException}s: {@link TurnNotCompletedException} is a turn that ended
 * without an answer, and a session's {@code TurnRefusedException} a turn refused before it existed.
 */
public final class TurnFailedException extends TurnException {

    private final transient TurnFailure failure;

    /**
     * @param cause what was thrown under the turn; {@code null} where the failure is read back
     *              from a turn that has been recorded
     */
    public TurnFailedException(TurnFailure failure, Throwable cause) {
        super(failure.message(), cause);
        this.failure = failure;
    }

    public TurnFailure failure() {
        return failure;
    }

    /**
     * The failure a throwable reports: the one of the first {@code TurnFailedException} among it
     * and its causes, else a failure of {@link TurnFailure.Kind#OTHER} with its message.
     */
    public static TurnFailure failureOf(Throwable thrown) {
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            if (cause instanceof TurnFailedException failed) {
                return failed.failure();
            }
        }
        return new TurnFailure(TurnFailure.Kind.OTHER, thrown.getMessage());
    }
}
