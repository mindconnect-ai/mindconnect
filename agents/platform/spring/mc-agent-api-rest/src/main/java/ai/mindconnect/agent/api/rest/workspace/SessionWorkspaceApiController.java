package ai.mindconnect.agent.api.rest.workspace;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.workspace.SessionWorkspaceApiService;
import ai.mindconnect.agent.api.service.workspace.WorkspaceListingView;
import ai.mindconnect.agent.management.directory.SessionFileBrowser;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** External REST API for the files a session works on: what {@link SessionWorkspaceApiService} does, over HTTP. */
@Tag(name = "Workspace", description = "The files in the directories a session works in.")
@RestController
@RequestMapping("/api/sessions/{sessionId}/workspace")
public class SessionWorkspaceApiController {

    private static final String WHERE = " `root` is one of the session's roots, `path` relative to it with forward "
            + "slashes; 404 (not_found) for a session the caller may not write to, a root that is not the "
            + "session's or a path that leaves it.";

    private final SessionWorkspaceApiService sessionWorkspaceApiService;

    public SessionWorkspaceApiController(ManagementRuntime runtime) {
        this.sessionWorkspaceApiService = new SessionWorkspaceApiService(runtime);
    }

    @Operation(summary = "List the roots of a session's files",
            description = "The working directory, the additional directories and the session's own directory, "
                    + "those that exist; or the workspace an environment server keeps for the session.")
    @GetMapping("/roots")
    public ApiList<String> getRoots(@PathVariable String sessionId) {
        return ApiList.of(sessionWorkspaceApiService.getRoots(SessionId.of(sessionId)));
    }

    @Operation(summary = "List a directory of a session's files",
            description = "Answers {root, path, entries, truncated}, each entry {name, path, directory, size, "
                    + "modified}, folders first; without `path` the root itself." + WHERE)
    @GetMapping("/files")
    public WorkspaceListingView list(@PathVariable String sessionId, @RequestParam String root,
                                     @RequestParam(defaultValue = "") String path) {
        return sessionWorkspaceApiService.list(SessionId.of(sessionId), root, path);
    }

    @Operation(summary = "Download a file of a session", description = "The file's bytes, as an attachment." + WHERE)
    @GetMapping("/content")
    public ResponseEntity<InputStreamResource> content(@PathVariable String sessionId, @RequestParam String root,
                                                       @RequestParam String path) {
        SessionFileBrowser.Content file = sessionWorkspaceApiService.open(SessionId.of(sessionId), root, path);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM).contentLength(file.size())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.name()).build().toString())
                .body(new InputStreamResource(file.stream()));
    }

    @Operation(summary = "Replace the text of a file of a session",
            description = "The request body is the new text. Answers the file's entry. 400 (invalid) for a text "
                    + "larger than a file may be edited at." + WHERE)
    @PutMapping(value = "/content", consumes = MediaType.TEXT_PLAIN_VALUE)
    public SessionFileBrowser.Entry write(@PathVariable String sessionId, @RequestParam String root,
                                          @RequestParam String path, @RequestBody(required = false) String text) {
        return sessionWorkspaceApiService.write(SessionId.of(sessionId), root, path, text);
    }

    @Operation(summary = "Delete a file or a folder of a session",
            description = "A folder goes with everything in it; a root is never deleted." + WHERE)
    @DeleteMapping("/content")
    public ResponseEntity<Void> delete(@PathVariable String sessionId, @RequestParam String root,
                                       @RequestParam String path) {
        sessionWorkspaceApiService.delete(SessionId.of(sessionId), root, path);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Download a directory of a session as a zip",
            description = "Without `path` the whole root. 413 when it holds more than an archive may." + WHERE)
    @GetMapping(value = "/zip", produces = "application/zip")
    public ResponseEntity<StreamingResponseBody> zip(@PathVariable String sessionId, @RequestParam String root,
                                                     @RequestParam(defaultValue = "") String path) {
        SessionFileBrowser.Archive archive = sessionWorkspaceApiService.archive(SessionId.of(sessionId), root, path);
        if (archive.tooLarge()) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "The directory is too large for a zip");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(archive.name()).build().toString())
                .body(archive::writeTo);
    }
}
