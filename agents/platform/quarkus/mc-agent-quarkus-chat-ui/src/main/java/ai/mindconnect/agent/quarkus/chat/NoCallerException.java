package ai.mindconnect.agent.quarkus.chat;

/** A screen asked who calls and the request is nobody's; answered as {@code 401}. */
public final class NoCallerException extends RuntimeException {

    NoCallerException() {
        super("The request has no caller");
    }
}
