package ai.mindconnect.agent.api.rest.service;

import ai.mindconnect.agent.api.rest.dto.ConflictJson;

/** A request the REST API answers with {@code 409 Conflict}; nothing was changed. */
public class ConflictException extends RuntimeException {

    private final ConflictJson.Code code;

    public ConflictException(ConflictJson.Code code, String message) {
        super(message);
        this.code = code;
    }

    public ConflictJson.Code code() {
        return code;
    }
}
