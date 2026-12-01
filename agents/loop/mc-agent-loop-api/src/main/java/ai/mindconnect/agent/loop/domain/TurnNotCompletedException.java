package ai.mindconnect.agent.loop.domain;

/**
 * A question asked in one call that got no answer: the turn waits for a
 * person, reached its round cap or was cancelled. The outcome says which, and
 * for a turn that waits it lists what to answer, so the caller can resume
 * the turn on the same conversation.
 *
 * <p>One of the {@link TurnException}s: {@link TurnFailedException} is a turn that broke off, and a
 * session's {@code TurnRefusedException} a turn refused before it existed.
 */
public final class TurnNotCompletedException extends TurnException {

    private final transient TurnOutcome outcome;

    public TurnNotCompletedException(TurnOutcome outcome) {
        super("The turn ended without an answer: " + outcome, null);
        this.outcome = outcome;
    }

    public TurnOutcome outcome() {
        return outcome;
    }
}
