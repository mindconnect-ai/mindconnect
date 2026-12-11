package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.service.SessionUiService;
import ai.mindconnect.common.DomainException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * What the screens refuse with a {@link DomainException}, as a status without a body: not found as 404, invalid
 * as 400. What a session's dialogs cannot show now ({@link SessionUiService#UNAVAILABLE}) is 503, an action of
 * theirs that failed ({@link SessionUiService#FAILED}) 500, both with the message as the body. Any other code is
 * left to the default handling.
 */
@RestControllerAdvice(basePackageClasses = UiServiceAdvice.class)
public class UiServiceAdvice {

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<?> refused(DomainException e) {
        return switch (e.code()) {
            case "NOT_FOUND" -> ResponseEntity.notFound().build();
            case "INVALID" -> ResponseEntity.badRequest().build();
            case SessionUiService.UNAVAILABLE -> ResponseEntity.status(503).body(e.getMessage());
            case SessionUiService.FAILED -> ResponseEntity.status(500).body(e.getMessage());
            default -> throw e;
        };
    }
}
