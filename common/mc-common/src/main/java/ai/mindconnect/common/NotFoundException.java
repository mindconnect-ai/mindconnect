package ai.mindconnect.common;

/**
 * What a call names by its id does not exist, or the caller may not see it: a session, a turn, an agent, a tool.
 * A {@code find…} answers empty instead; a {@code get…}, an update or a delete of an unknown id throws this. The
 * REST API answers it with {@code 404 not_found}.
 */
public class NotFoundException extends DomainException {

    public static final String CODE = "NOT_FOUND";

    public NotFoundException(String message) {
        super(CODE, message);
    }

    /** {@code entity} with this {@code id} is not there, in the words "Session not found: 42". */
    public static NotFoundException of(String entity, Object id) {
        return new NotFoundException(entity + " not found: " + id);
    }
}
