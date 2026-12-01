package ai.mindconnect.agent.session.domain;

import ai.mindconnect.agent.loop.domain.TurnException;

/**
 * A turn was refused before it existed: an input guard or a {@link SessionHook#TURN_INPUT} hook
 * stopped what the user sent. Thrown where the turn is submitted — by {@code start}, {@code ask}
 * and {@code followUp} of the runtime and by {@code submit} of the turn service — so the caller can
 * show the user the {@link #reason()}.
 */
public final class TurnRefusedException extends TurnException {

    private final String reason;

    /** @param reason what the guard says the user is told */
    public TurnRefusedException(String reason) {
        super("The turn was refused: " + reason, null);
        this.reason = reason;
    }

    /** What the guard that refused the turn says the user is told. */
    public String reason() {
        return reason;
    }
}
