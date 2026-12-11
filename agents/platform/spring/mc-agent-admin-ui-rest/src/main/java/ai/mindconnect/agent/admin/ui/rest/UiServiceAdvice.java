package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.common.DomainException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * What the controllers of this package refuse with a {@link DomainException}, as a status without a body: not found
 * as 404, invalid as 400. Any other code is left to the default handling. The endpoints' refusals are
 * {@link UiEndpointConfig#refusals}.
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
