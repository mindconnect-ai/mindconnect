package ai.mindconnect.agent.session.api.domain;

/**
 * A turn was refused before it existed: an input guard or a {@link SessionHook#TURN_INPUT} hook
 * stopped what the user sent. Thrown where the turn is submitted — by {@code start}, {@code ask}
 * and {@code followUp} of the runtime and by {@code submit} of the turn service — so the caller can
 * show the user the {@link #reason()}.
 *
 * <p>An {@link IllegalArgumentException}, as every other input refused at once is: whoever answers
 * those with a bad request goes on doing so. One of a family with the loop's
 * {@link ai.mindconnect.agent.loop.domain.TurnNotCompletedException}, a turn that ended without an
 * answer, and {@link ai.mindconnect.agent.loop.domain.TurnFailedException}, a turn that broke off.
 */
public final class TurnRefusedException extends IllegalArgumentException {

    private final String reason;

    /** @param reason what the guard says the user is told */
    public TurnRefusedException(String reason) {
        super("The turn was refused: " + reason);
        this.reason = reason;
    }

    /** What the guard that refused the turn says the user is told. */
    public String reason() {
        return reason;
    }
}
