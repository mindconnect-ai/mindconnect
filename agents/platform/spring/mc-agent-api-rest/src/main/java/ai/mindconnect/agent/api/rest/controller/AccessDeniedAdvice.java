package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Every refusal of the installation's access policy that reaches a controller — the REST API's, the chat's,
 * the admin screens' — is a {@code 403}: the management services the registry hands out ask the policy
 * themselves, in the request's scope, and refuse with {@link AccessDeniedException} what the caller may see
 * but not do. What the caller may not see they answer as missing, which the controllers make a {@code 404}.
 * A controller that answers the refusal itself goes first; so does every other advice.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class AccessDeniedAdvice {

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<String> denied(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
    }
}
