package ai.mindconnect.agent.api.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The one endpoint for anybody, signed in or not: which version the server is and which REST protocol it speaks
 * ({@link ApiVersion}), so a client knows before it does anything else. Reads nothing of a namespace, a user or a
 * store, and no scope is bound for it ({@link #answers}); the security of every host lets {@code GET} {@link #PATH}
 * through without sign-in.
 */
@Tag(name = "Version")
@RestController
public class ApiVersionController {

    public static final String PATH = "/api/version";

    /** Whether the request is this endpoint's: {@code GET} {@link #PATH}, nothing below it, no other method. */
    public static boolean answers(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return "GET".equals(request.getMethod()) && PATH.equals(path);
    }

    @Operation(summary = "The server's version and REST protocol",
            description = "Answered without sign-in: `version` is the server's build version, `api` the number of "
                    + "the REST and SSE protocol, which rises only when the API breaks (servers before it, 0.8.4 and "
                    + "earlier, have no such endpoint and count as 1).")
    @GetMapping(PATH)
    public ApiVersion getVersion() {
        return ApiVersion.current();
    }
}
