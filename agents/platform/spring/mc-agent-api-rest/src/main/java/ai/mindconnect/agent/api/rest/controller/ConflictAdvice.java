package ai.mindconnect.agent.api.rest.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.rest.service.ConflictException;
import ai.mindconnect.common.StaleVersionException;

/**
 * Every {@code 409 Conflict} of the REST API: a request that is well formed and does not fit what is
 * stored. The body is a {@link ApiError}, whatever the conflict is about.
 */
@RestControllerAdvice(basePackages = "ai.mindconnect.agent.api.rest")
public class ConflictAdvice {

    /** Something was saved by someone else since the client read it: it reads again and decides. */
    @ExceptionHandler(StaleVersionException.class)
    public ResponseEntity<ApiError> conflict(StaleVersionException e) {
        return conflict(new ApiError(e.getMessage(), ApiError.Code.STALE_VERSION,
                e.expectedVersion(), e.storedVersion()));
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiError> conflict(ConflictException e) {
        return conflict(new ApiError(e.getMessage(), e.code(), null, null));
    }

    private static ResponseEntity<ApiError> conflict(ApiError body) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
