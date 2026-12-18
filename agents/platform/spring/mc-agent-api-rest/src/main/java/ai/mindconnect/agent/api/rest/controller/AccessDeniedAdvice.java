package ai.mindconnect.agent.api.rest.controller;

import java.util.NoSuchElementException;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.common.NotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Every refusal of the installation's access policy that reaches a controller — the chat's, the admin screens',
 * the workflow API's — is a {@code 403}, in plain text; the REST API's own controllers answer it as an
 * {@link ai.mindconnect.agent.api.service.ApiError} first ({@link ApiErrorAdvice}): the management services the registry hands out ask the policy
 * themselves, in the request's scope, and refuse with {@link AccessDeniedException} what the caller may see
 * but not do. What the caller may not see they answer as missing — empty, or {@link NotFoundException} ({@link NoSuchElementException} still)
 * where a write names it — which is a {@code 404}, as for what does not exist. A controller that answers the refusal itself goes first; so does every other advice.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class AccessDeniedAdvice {

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<String> denied(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
    }

    @ExceptionHandler({NotFoundException.class, NoSuchElementException.class})
    public ResponseEntity<String> notFound(RuntimeException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
    }
}
