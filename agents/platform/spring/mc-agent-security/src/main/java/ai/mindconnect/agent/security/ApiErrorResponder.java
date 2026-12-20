package ai.mindconnect.agent.security;

import ai.mindconnect.jackson.JsonMapperFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the API answers a request it does not let through: the status and the
 * {@code WWW-Authenticate} header a bearer client expects, plus the REST API's
 * one error shape, so a client reads this refusal as any other —
 * {@code {"error":"…","code":"unauthorized"}}, {@code forbidden} for a 403,
 * {@code invalid} for a malformed {@code Authorization} header. The two keys are
 * written here: this module does not depend on the REST module's error type.
 * Under {@code /v1}, the OpenAI-compatible API, the refusal is in OpenAI's shape
 * instead, as every other answer there: {@code {"error":{"type":"authentication_error","message":"…"}}}
 * ({@code permission_error} for a 403, {@code invalid_request_error} for a malformed header).
 *
 * <p>Without a token the message says what kind of token to send; with a
 * rejected one it repeats why it was rejected, the same text the
 * {@code WWW-Authenticate} header carries.
 */
public class ApiErrorResponder implements AuthenticationEntryPoint, AccessDeniedHandler {

    static final String TOKEN_REQUIRED =
            "A bearer token is required: a personal API token (mct_...) or an access token of the identity provider";
    static final String ACCESS_DENIED = "Access denied";

    private final ObjectMapper json;

    private final BearerTokenAuthenticationEntryPoint unauthorized = new BearerTokenAuthenticationEntryPoint();
    private final BearerTokenAccessDeniedHandler forbidden = new BearerTokenAccessDeniedHandler();

    public ApiErrorResponder(JsonMapperFactory json) {
        this.json = json.create();
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException exception) throws IOException {
        // Sets the status (401, or 400 for a malformed Authorization header) and the header.
        unauthorized.commence(request, response, exception);
        write(request, response, exception instanceof OAuth2AuthenticationException oauth
                && oauth.getError().getDescription() != null
                ? oauth.getError().getDescription()
                : TOKEN_REQUIRED);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException exception) throws IOException {
        forbidden.handle(request, response, exception);
        write(request, response, ACCESS_DENIED);
    }

    private void write(HttpServletRequest request, HttpServletResponse response, String message) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        if (openAiCompatible(request)) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("type", switch (response.getStatus()) {
                case 401 -> "authentication_error";
                case 403 -> "permission_error";
                default -> "invalid_request_error";
            });
            error.put("message", message);
            body.put("error", error);
        } else {
            body.put("error", message);
            body.put("code", switch (response.getStatus()) {
                case 401 -> "unauthorized";
                case 403 -> "forbidden";
                default -> "invalid";
            });
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(json.writeValueAsString(body));
    }

    /** A request of the OpenAI-compatible API: {@code /v1/…}, also under a namespace. */
    private static boolean openAiCompatible(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length()).matches("^(/ns/[^/]+)?/v1(/.*)?$");
    }
}
