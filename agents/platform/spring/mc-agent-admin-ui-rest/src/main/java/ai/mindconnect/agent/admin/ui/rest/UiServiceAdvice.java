package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.common.DomainException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Admin UI: answers a DomainException from the controllers of this package as a bare status, not
 * found 404 and invalid 400.
 */
@RestControllerAdvice(basePackageClasses = UiServiceAdvice.class)
public class UiServiceAdvice {

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<?> refused(DomainException e) {
        return switch (e.code()) {
            case "NOT_FOUND" -> ResponseEntity.notFound().build();
            case "INVALID" -> ResponseEntity.badRequest().build();
            default -> throw e;
        };
    }
}
