package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.api.service.ApiError;

/**
 * Whatever no advice answered under {@code /api} — an address no endpoint has, a method or media type an endpoint
 * does not take, a failure of the server — as the API's {@code {error, code}}: Spring's refusals with their status,
 * anything else as {@code 500 failed}, whose cause goes to the log and not to the caller. Asked after the advices, so
 * an endpoint's own answer comes first; other addresses are left to the host.
 */
public final class ApiErrorResolver implements HandlerExceptionResolver {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorResolver.class);
    private static final Pattern API = Pattern.compile("^(/ns/[^/]+)?/api(/.*)?$");
    private final ObjectMapper json = new JsonMapperFactory(List.of()).create();

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response, Object handler,
                                         Exception failure) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!API.matcher(path).matches() || response.isCommitted()) return null;
        ApiError error = errorOf(request.getMethod(), path, failure);
        try {
            response.resetBuffer();
            response.setStatus(error.code() == ApiError.Code.FAILED ? 500 : statusOf(failure, error));
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", error.error());
            body.put("code", WireJson.wireName(error.code()));
            json.writeValue(response.getOutputStream(), body);
        } catch (IOException e) {
            log.debug("Could not answer {} {}: {}", request.getMethod(), path, e.toString());
        }
        return new ModelAndView();
    }

    static ApiError errorOf(String method, String path, Exception failure) {
        if (failure instanceof NoResourceFoundException || failure instanceof NoHandlerFoundException) {
            return ApiError.of(ApiError.Code.NOT_FOUND, "No endpoint " + method + " " + path);
        }
        if (failure instanceof HttpMessageNotReadableException unreadable) {
            return ApiError.of(ApiError.Code.INVALID, ApiErrorAdvice.unreadableBody(unreadable.getMostSpecificCause()));
        }
        if (failure instanceof ErrorResponse refusal) {
            return ApiErrorAdvice.refusalOf(refusal);
        }
        log.error("{} {} failed", method, path, failure);
        return ApiError.of(ApiError.Code.FAILED, "The server failed to answer " + method + " " + path
                + "; its log says why");
    }

    private static int statusOf(Exception failure, ApiError error) {
        return failure instanceof ErrorResponse refusal ? refusal.getStatusCode().value()
                : ApiErrorAdvice.statusOf(error.code()).value();
    }
}
