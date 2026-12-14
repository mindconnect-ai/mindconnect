package ai.mindconnect.agent.api.service.auth;

/**
 * A request refused before it does anything: the session it names is not the caller's to see or to change. The
 * web layer answers it as its status — 404, 403 — with the message as the reason.
 */
public class RequestRefusedException extends RuntimeException {

    public enum Reason {
        NOT_FOUND,
        FORBIDDEN
    }

    private final Reason reason;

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
