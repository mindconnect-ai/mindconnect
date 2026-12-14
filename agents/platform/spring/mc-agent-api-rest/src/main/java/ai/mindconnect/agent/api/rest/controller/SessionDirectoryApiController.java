package ai.mindconnect.agent.api.rest.controller;
import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.session.ChangeDirectoriesRequest;
import ai.mindconnect.agent.api.service.session.SessionDirectoryApiService;
import ai.mindconnect.agent.api.service.session.SessionSummary;
import ai.mindconnect.agent.management.domain.WorkingDirectoryListing;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The directories a chat works in: the server's tree the caller may choose from, and changing a
 * session's working and additional directories ({@link SessionDirectoryApiService}).
 * Someone else's session answers 404, like one that does not exist.
 */
@RestController
@RequestMapping("/api")
public class SessionDirectoryApiController {

    private static final Logger log = LoggerFactory.getLogger(SessionDirectoryApiController.class);

    private final SessionDirectoryApiService sessionDirectoryApiService;

    public SessionDirectoryApiController(SessionDirectoryApiService sessionDirectoryApiService) {
        this.sessionDirectoryApiService = sessionDirectoryApiService;
    }

    /** A directory that does not exist, lies outside the root or may not be chosen at all: the caller's mistake. */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() == null ? "bad request" : e.getMessage()));
    }

    @Operation(tags = "Sessions", summary = "List the directories the caller may work in",
            description = "One level of the server's tree under `mindconnect.tools.working-dir-root` "
                    + "(the caller's own root when it carries `{user}`): the directory at `path`, its "
                    + "parent, its sub-directories. Without `path`, the root. 400 when `path` lies "
                    + "outside the root or is no directory.")
    @GetMapping("/directories")
    public WorkingDirectoryListing listDirectories(
            @RequestParam(required = false) String path, @CurrentUser UserId caller) {
        return sessionDirectoryApiService.listDirectories(path == null ? "" : path, caller);
    }

    @Operation(tags = "Sessions", summary = "Change a session's working directory",
            description = "Moves the session to another directory: the file tools' base directory, "
                    + "named in the prompt from the next turn on. Body `{\"workingDirectory\": \"/path\", "
                    + "\"additionalDirectories\": [\"/other\"]}`; a null or blank workingDirectory clears it, an "
                    + "absent additionalDirectories keeps the current ones, an empty list clears them. 400 when a "
                    + "directory does not exist or lies outside `mindconnect.tools.working-dir-root`; "
                    + "404 when the session is not the caller's.")
    @PutMapping("/sessions/{sessionId}/directories")
    public SessionSummary changeDirectories(@PathVariable String sessionId,
                                            @RequestBody ChangeDirectoriesRequest request,
                                            @CurrentUser UserId caller) {
        log.info("PUT /api/sessions/{}/directories workingDirectory={} additionalDirectories={}", sessionId,
                request.workingDirectory(), request.additionalDirectories());
        return sessionDirectoryApiService.changeDirectories(SessionId.of(sessionId), request, caller);
    }
}
