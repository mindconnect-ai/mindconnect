package ai.mindconnect.llm.model.domain;

/**
 * Thrown by an {@link ai.mindconnect.llm.model.port.out.LlmChatModel} when the provider answered
 * the call with an error — an HTTP error status, such as 401 for a rejected key, or an error the
 * stream reported. What a provider says is an expected failure of a call, not a fault of the
 * runtime, and a caller may tell the two apart by this type.
 *
 * <p>{@code status} carries the provider HTTP status, or 0 when the error came in the stream.
 */
public class LlmProviderException extends RuntimeException {

    private final int status;

    public LlmProviderException(int status, String message) {
        super(message);
        this.status = status;
    }

    public int status() {
        return status;
    }

    /** Whether trying again later may succeed; {@link LlmTransientException} says yes. */
    public boolean retryable() {
        return false;
    }
}
