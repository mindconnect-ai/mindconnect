package ai.mindconnect.agent.api.rest.service;

import ai.mindconnect.agent.api.service.ApiError;

/** A request the REST API answers with {@code 409 Conflict}; nothing was changed. */
public class ConflictException extends RuntimeException {

    private final ApiError.Code code;

    public ConflictException(ApiError.Code code, String message) {
        super(message);
        this.code = code;
    }

    public ApiError.Code code() {
        return code;
    }
}
