package ai.mindconnect.agent.api.rest.controller;

import java.util.Arrays;
import java.util.NoSuchElementException;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;

import org.springframework.beans.TypeMismatchException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.api.service.ApiError;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.common.DomainException;
import ai.mindconnect.common.StaleVersionException;

/**
 * Every refusal of the REST API, as an {@link ApiError}: invalid as {@code 400}, no caller as {@code 401}, forbidden
 * as {@code 403}, not found as {@code 404}, a conflict with what is stored — a stale version, a name taken — as
 * {@code 409}, a capability the application does not have as {@code 503}. The workflow API ({@code /api/workflows})
 * answers what is missing or invalid itself; a refusal of the access policy there is answered here. Before the advice every screen shares
 * ({@link AccessDeniedAdvice}), so the API answers a refusal of the access policy with the same body.
 */
@RestControllerAdvice(basePackages = {"ai.mindconnect.agent.api.rest", "ai.mindconnect.workflow.admin.api"})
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

    /** A session the caller may not see or change, refused before anything is done. */
    @ExceptionHandler(RequestRefusedException.class)
    public ResponseEntity<ApiError> refused(RequestRefusedException e) {
        return answer(ApiError.of(switch (e.reason()) {
            case NOT_FOUND -> ApiError.Code.NOT_FOUND;
            case FORBIDDEN -> ApiError.Code.FORBIDDEN;
        }, e.getMessage()));
    }

    /**
     * What the request says cannot be used: a value the runtime refuses, a body that is no JSON or of the wrong
     * shape, a parameter of the wrong type, a message a guard stops before its turn exists.
     */
    @ExceptionHandler({IllegalArgumentException.class, TypeMismatchException.class, TurnRefusedException.class})
    public ResponseEntity<ApiError> invalid(Exception e) {
        return answer(ApiError.of(ApiError.Code.INVALID, e.getMessage() == null ? "Bad request" : e.getMessage()));
    }

    /**
     * A body that cannot be read, said in the API's words rather than the JSON library's: a key the body may not
     * have, named with the ones it may; a value of the wrong kind, named by where it is; no JSON at all.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException e) {
        return answer(ApiError.of(ApiError.Code.INVALID, unreadableBody(e.getMostSpecificCause())));
    }

    /** What a body that cannot be read is told, in the API's words; the voice socket tells its commands so too. */
    public static String unreadableBody(Throwable cause) {
        if (cause instanceof UnrecognizedPropertyException unknown) {
            return "Unknown key \"" + where(unknown) + "\"" + (unknown.getKnownPropertyIds() == null ? ""
                    : "; the keys there are " + unknown.getKnownPropertyIds().stream().map(String::valueOf).sorted()
                    .collect(Collectors.joining(", ")));
        }
        if (cause instanceof InvalidFormatException format && format.getTargetType() != null
                && format.getTargetType().isEnum()) {
            return "\"" + format.getValue() + "\" is no value of \"" + where(format) + "\": one of "
                    + Arrays.stream(format.getTargetType().getEnumConstants())
                    .map(constant -> WireJson.wireName((Enum<?>) constant)).collect(Collectors.joining(", ", "[", "]"));
        }
        if (cause instanceof MismatchedInputException mismatched && !mismatched.getPath().isEmpty()) {
            return "The value of \"" + where(mismatched) + "\" is of the wrong kind";
        }
        if (cause instanceof JsonProcessingException) {
            return "The body is no JSON of the shape this endpoint takes";
        }
        return "The body is missing or cannot be read";
    }

    /** Where in the body: the keys and indexes down to the value, {@code parts[0].kind}. */
    private static String where(JsonMappingException e) {
        StringBuilder path = new StringBuilder();
        for (JsonMappingException.Reference step : e.getPath()) {
            if (step.getFieldName() != null) {
                path.append(path.isEmpty() ? "" : ".").append(step.getFieldName());
            } else if (step.getIndex() >= 0) {
                path.append('[').append(step.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    @ExceptionHandler(NotConfiguredException.class)
    public ResponseEntity<ApiError> notConfigured(NotConfiguredException e) {
        return answer(ApiError.of(ApiError.Code.NOT_CONFIGURED, e.getMessage()));
    }

    /**
     * What Spring refuses around the controller, with the status it gives: a request without a caller (401), a
     * parameter or part missing, a media type the endpoint does not take.
     */
    @ExceptionHandler({ErrorResponseException.class, ServletRequestBindingException.class,
            HttpMediaTypeNotSupportedException.class, MissingServletRequestPartException.class})
    public ResponseEntity<ApiError> refusedAroundTheController(Exception e) {
        ErrorResponse refusal = (ErrorResponse) e;
        return ResponseEntity.status(refusal.getStatusCode()).body(refusalOf(refusal));
    }

    /** One of Spring's refusals as the API's, by its status: 405, 406, 415 and the like are {@code invalid}. */
    static ApiError refusalOf(ErrorResponse refusal) {
        HttpStatusCode status = refusal.getStatusCode();
        ApiError.Code code = switch (status.value()) {
            case 401 -> ApiError.Code.UNAUTHORIZED;
            case 403 -> ApiError.Code.FORBIDDEN;
            case 404 -> ApiError.Code.NOT_FOUND;
            case 413 -> ApiError.Code.TOO_LARGE;
            case 503 -> ApiError.Code.NOT_CONFIGURED;
            default -> status.is5xxServerError() ? ApiError.Code.FAILED : ApiError.Code.INVALID;
        };
        String detail = refusal.getBody().getDetail();
        return ApiError.of(code, detail != null ? detail : HttpStatus.valueOf(status.value()).getReasonPhrase());
    }

    /** The status of a refusal by its code. */
    static HttpStatus statusOf(ApiError.Code code) {
        return switch (code) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case UNAUTHORIZED -> HttpStatus.UNAUTHORIZED;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND, TURN_NOT_RUNNING -> HttpStatus.NOT_FOUND;
            case TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE;
            case NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
            case FAILED -> HttpStatus.INTERNAL_SERVER_ERROR;
            case STALE_VERSION, NAME_TAKEN, READ_ONLY, UNFINISHED_TURN, WRONG_KIND -> HttpStatus.CONFLICT;
        };
    }

    /** {@code error} with the status of its code. */
    static ResponseEntity<ApiError> answer(ApiError error) {
        return ResponseEntity.status(statusOf(error.code())).body(error);
    }
}
