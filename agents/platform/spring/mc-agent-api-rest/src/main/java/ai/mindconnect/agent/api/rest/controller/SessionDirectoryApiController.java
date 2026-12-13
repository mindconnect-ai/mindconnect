package ai.mindconnect.agent.api.rest.controller;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.SessionDirectoryChange;
import ai.mindconnect.agent.api.service.auth.SessionAccess;
import ai.mindconnect.agent.api.service.dto.SessionSummary;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.plugin.PluginRegistry;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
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
 * session's working and additional directories ({@link SessionDirectoryChange}, which the chat UI uses too).
 * Someone else's session answers 404, like one that does not exist ({@link SessionAccess}).
 */
@RestController
@RequestMapping("/api")
public class SessionDirectoryApiController {

    private static final Logger log = LoggerFactory.getLogger(SessionDirectoryApiController.class);

    private final SessionDirectoryChange sessionDirectoryChange;
    private final SessionAccess sessionAccess;
    private final PluginRegistry registry;
    /** The runtime in the request's scope: where a session is opened as a handle for its turn underway. */
    private final ScopedManagement scopedManagement;
    private final WorkingDirBrowser dirBrowser;

    public SessionDirectoryApiController(SessionDirectoryChange sessionDirectoryChange, SessionAccess sessionAccess,
                                         PluginRegistry registry, ScopedManagement scopedManagement,
                                         @Nullable WorkingDirBrowser dirBrowser) {
        this.sessionDirectoryChange = sessionDirectoryChange;
        this.sessionAccess = sessionAccess;
        this.registry = registry;
        this.scopedManagement = scopedManagement;
        // A host that defines no browser gets one over the directory policy — the same tree, without a bean.
        this.dirBrowser = dirBrowser != null ? dirBrowser : new WorkingDirBrowser(registry.get(WorkingDirPolicy.class));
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
    public WorkingDirBrowser.Listing listDirectories(
            @RequestParam(required = false) String path, @CurrentUser UserId caller) {
        return dirBrowser.list(caller.value(), path);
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
                                          @RequestBody Map<String, Object> body,
                                          @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        Object dir = body == null ? null : body.get("workingDirectory");
        String workingDir = dir == null ? null : dir.toString();
        List<String> additionalDirs = null;
        if (body != null && body.get("additionalDirectories") instanceof List<?> raw) {
            additionalDirs = raw.stream().filter(java.util.Objects::nonNull).map(Object::toString).toList();
        }
        log.info("PUT /api/sessions/{}/directories workingDirectory={} additionalDirectories={}", id, workingDir,
                additionalDirs);
        ManagedSession current = registry.get(SessionManagement.class).getSession(id);
        return answered(sessionDirectoryChange.changeDirectories(current.id(), new SessionDirectories(
                workingDir == null || workingDir.isBlank() ? Optional.empty() : Optional.of(Path.of(workingDir)),
                additionalDirs == null ? current.directories().additionalDirectories()
                        : additionalDirs.stream().filter(each -> !each.isBlank()).map(Path::of).toList())));
    }

    /** The session with the turn underway in it: what a list of sessions shows as busy or waiting. */
    private SessionSummary answered(ManagedSession session) {
        return SessionSummary.of(session, scopedManagement
                .openExistingSession(session.id()).flatMap(SessionHandle::findUnfinishedTurn).map(TurnHandle::getTurn));
    }

    /** The session's id once the caller may do {@code action} with it ({@link SessionAccess#require}). */
    private SessionId accessible(String sessionId, UserId caller, AccessAction action) {
        SessionId id = SessionId.of(sessionId);
        sessionAccess.require(id, caller, action);
        return id;
    }
}
