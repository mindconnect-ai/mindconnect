package ai.mindconnect.adminui.ui.controller;

import ai.mindconnect.common.DomainException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * What the screens refuse with a {@link DomainException}, as a status without a body: not found as 404, invalid
 * as 400. Any other code is left to the default handling.
 */
@RestControllerAdvice(basePackageClasses = UiServiceAdvice.class)
public class UiServiceAdvice {

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<Void> refused(DomainException e) {
        return switch (e.code()) {
            case "NOT_FOUND" -> ResponseEntity.notFound().build();
            case "INVALID" -> ResponseEntity.badRequest().build();
            default -> throw e;
        };
    }
}
