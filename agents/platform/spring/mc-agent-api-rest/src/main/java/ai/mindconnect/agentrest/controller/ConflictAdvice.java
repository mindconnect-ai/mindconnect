package ai.mindconnect.agentrest.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import ai.mindconnect.agentrest.dto.ConflictJson;
import ai.mindconnect.agentrest.service.ConflictException;
import ai.mindconnect.common.StaleVersionException;

/**
 * Every {@code 409 Conflict} of the REST API: a request that is well formed and does not fit what is
 * stored. The body is a {@link ConflictJson}, whatever the conflict is about.
 */
@RestControllerAdvice(basePackages = "ai.mindconnect.agentrest")
public class ConflictAdvice {

    /** Something was saved by someone else since the client read it: it reads again and decides. */
    @ExceptionHandler(StaleVersionException.class)
    public ResponseEntity<ConflictJson> conflict(StaleVersionException e) {
        return conflict(new ConflictJson(e.getMessage(), ConflictJson.Code.STALE_VERSION,
                e.expectedVersion(), e.storedVersion()));
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ConflictJson> conflict(ConflictException e) {
        return conflict(new ConflictJson(e.getMessage(), e.code(), null, null));
    }

    private static ResponseEntity<ConflictJson> conflict(ConflictJson body) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
