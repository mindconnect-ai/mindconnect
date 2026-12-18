package ai.mindconnect.agent.api.service;

import ai.mindconnect.agent.api.service.ApiError;

/** A request the REST API answers with {@code 409 Conflict}; nothing was changed. */
public class ConflictException extends RuntimeException {

    private final ApiError.Code code;

    public ConflictException(ApiError.Code code, String message) {
        super(message);
        this.code = code;
    }

    /** A change refused while a turn is under way in the session: {@link ApiError.Code#UNFINISHED_TURN}. */
    public static ConflictException unfinishedTurn(IllegalStateException turnUnderWay) {
        return new ConflictException(ApiError.Code.UNFINISHED_TURN, turnUnderWay.getMessage());
    }

    public ApiError.Code code() {
        return code;
    }
}
