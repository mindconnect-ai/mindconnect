package ai.mindconnect.agent.api.service.auth;

/**
 * A request refused before it does anything: nobody is signed in ({@link CurrentCaller#require}), or the session
 * it names is not the caller's to see or to change ({@link SessionAccess#openOrRefuse}). The web layer answers it as
 * its status — 401, 404, 403 — with the message as the reason.
 */
public class RequestRefusedException extends RuntimeException {

    /** Why the request is refused. */
    public enum Reason {
        /** Nobody is signed in. */
        UNAUTHENTICATED,
        /** What it names does not exist, or the caller may not see it. */
        NOT_FOUND,
        /** The caller sees it but may not do this with it. */
        FORBIDDEN
    }

    private final Reason reason;

    /** @param message for the caller; {@code null} where the reason says it all */
    public RequestRefusedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public static RequestRefusedException noSuchSession() {
        return new RequestRefusedException(Reason.NOT_FOUND, "No such session");
    }
}
