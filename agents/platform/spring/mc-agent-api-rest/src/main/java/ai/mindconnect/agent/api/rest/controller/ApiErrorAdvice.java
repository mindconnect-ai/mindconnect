package ai.mindconnect.agent.api.rest.controller;

import java.util.NoSuchElementException;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;

/**
 * What the REST API refuses, as an {@link ApiError}: invalid as {@code 400}, forbidden as {@code 403}, not found
 * as {@code 404}, a conflict with what is stored — a stale version, a name taken — as {@code 409}. Before the
 * advice every screen shares, so the API answers a refusal of the access policy with the same body.
 */
@RestControllerAdvice(basePackages = "ai.mindconnect.agent.api.rest")
@Order(Ordered.LOWEST_PRECEDENCE - 1)
public class ApiErrorAdvice {

    /** Something was saved by someone else since the client read it: it reads again and decides. */
    @ExceptionHandler(StaleVersionException.class)
    public ResponseEntity<ApiError> conflict(StaleVersionException e) {
        return refused(e);
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiError> conflict(ConflictException e) {
        return answer(ApiError.of(e.code(), e.getMessage()));
    }

    /** A refusal of a code the API has none of is the server's failure. */
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ApiError> refused(DomainException e) {
        return answer(ApiError.of(e).orElseThrow(() -> e));
    }

    /** The caller may see it, but not do this with it. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiError> denied(AccessDeniedException e) {
        return answer(ApiError.of(ApiError.Code.FORBIDDEN, e.getMessage()));
    }

    /** What the caller may not see is answered as missing where a write names it, as what does not exist. */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ApiError> notFound(NoSuchElementException e) {
        return answer(ApiError.of(ApiError.Code.NOT_FOUND, e.getMessage()));
    }

    private static ResponseEntity<ApiError> answer(ApiError error) {
        HttpStatus status = switch (error.code()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND, TURN_NOT_RUNNING -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(error);
    }
}
