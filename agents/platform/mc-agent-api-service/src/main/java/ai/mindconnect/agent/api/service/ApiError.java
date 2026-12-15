package ai.mindconnect.agent.api.service;

import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonInclude;

import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;

/**
 * The body of a refused request of the REST API.
 *
 * @param error           what is in the way, for a person
 * @param code            the same for a program
 * @param expectedVersion the version the request was made from; {@code null} but for {@link Code#STALE_VERSION}
 * @param storedVersion   the version stored now; {@code null} but for {@link Code#STALE_VERSION}
 *
 * <p>A version that is {@code null} is left out of the body, as a stream leaves out what a frame does not carry:
 * only a {@code stale_version} has the two.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiError(String error, Code code, Long expectedVersion, Long storedVersion) {

    /** Why a request was refused. */
    public enum Code {
        /** The request cannot be used as it is: a value of the wrong shape, a field that cannot be cleared. */
        INVALID,
        /** The request has no caller: sign in first. */
        UNAUTHORIZED,
        /** The caller may see it, but not do this with it. */
        FORBIDDEN,
        /** There is none, or none the caller may see. */
        NOT_FOUND,
        /** Somebody saved it since the client read it; nothing was written. */
        STALE_VERSION,
        /** Another one has the name already. */
        NAME_TAKEN,
        /** It comes from the application's configuration and is changed there. */
        READ_ONLY,
        /** The messages belong to a turn that has not ended: cancel the turn first. */
        UNFINISHED_TURN,
        /**
         * The question is of another kind than the answer — a reply in words to an approval, a
         * decision to a question — and stays open.
         */
        WRONG_KIND,
        /** No turn runs in the session: nothing was said into one. */
        TURN_NOT_RUNNING,
        /** The upload is larger than the server takes. */
        TOO_LARGE,
        /** The application has the capability not configured: vector stores, memory, attachments. */
        NOT_CONFIGURED,
        /** The server could not do it; the message says why. */
        FAILED
    }

    public static ApiError of(Code code, String error) {
        return new ApiError(error, code, null, null);
    }

    /** The refusal as the API tells it; empty for a code it has none of. */
    public static Optional<ApiError> of(DomainException refusal) {
        if (refusal instanceof StaleVersionException stale) {
            return Optional.of(new ApiError(stale.getMessage(), Code.STALE_VERSION, stale.expectedVersion(),
                    stale.storedVersion()));
        }
        for (Code code : Code.values()) {
            if (code.name().equals(refusal.code())) return Optional.of(of(code, refusal.getMessage()));
        }
        return Optional.empty();
    }
}
