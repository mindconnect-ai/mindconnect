package ai.mindconnect.agent.api.rest.auth;

import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.io.IOException;

/**
 * A request refused before it does anything ({@link RequestRefusedException}: nobody signed in, a session the caller
 * may not see or change) answers as Spring answers a {@code ResponseStatusException}: the status, and the message as
 * the reason of the error page. A controller that answers the refusal itself goes first; so does every other advice.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class RequestRefusedAdvice {

    @ExceptionHandler(RequestRefusedException.class)
    public void refused(RequestRefusedException e, HttpServletResponse response) throws IOException {
        int status = statusOf(e.reason()).value();
        if (e.getMessage() == null || e.getMessage().isEmpty()) {
            response.sendError(status);
        } else {
            response.sendError(status, e.getMessage());
        }
    }

    /** The status a refusal answers with. */
    public static HttpStatus statusOf(RequestRefusedException.Reason reason) {
        return switch (reason) {
            case UNAUTHENTICATED -> HttpStatus.UNAUTHORIZED;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
        };
    }
}
