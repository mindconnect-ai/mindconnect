package ai.mindconnect.agent.loop.domain;

/**
 * A turn that gave the caller no answer, thrown where the caller waits for one: so one
 * {@code catch} covers every way a question asked in one call can come back empty. The cases are
 * {@link TurnFailedException}, a turn that broke off, {@link TurnNotCompletedException}, a turn
 * that ended without an answer, and a session's {@code TurnRefusedException}, a turn refused
 * before it existed.
 */
public abstract class TurnException extends RuntimeException {

    protected TurnException(String message, Throwable cause) {
        super(message, cause);
    }
}
