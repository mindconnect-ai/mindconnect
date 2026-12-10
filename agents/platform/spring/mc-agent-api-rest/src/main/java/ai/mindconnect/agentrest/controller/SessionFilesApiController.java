package ai.mindconnect.agentrest.controller;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agentrest.auth.SessionAccess;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.port.out.FileStore;
import io.swagger.v3.oas.annotations.Operation;
import ai.mindconnect.filestore.domain.StoredFile;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Attaches files to a chat session, Responses-API-style: multipart for
 * upload+attach in one call, or {@code {"fileId": ...}} for a file already in
 * the store. The work lives in {@link ai.mindconnect.agentrest.service.SessionFileService},
 * shared with the chat UI.
 *
 * <p>Every endpoint answers only the session's owner and the namespace's
 * admins — anyone else's session is a 404, like a missing one ({@link SessionAccess}). An upload is stored as
 * the caller's file, and a file attached by id must be one the caller may
 * read: attaching puts its content in front of the caller's model.
 */
@RestController
@RequestMapping("/api/sessions/{sessionId}/files")
public class SessionFilesApiController {

    private final FileStore fileStore;
    private final ai.mindconnect.agentrest.service.SessionFileService sessionFileService;
    private final SessionAccess sessionAccess;

    public SessionFilesApiController(FileStore fileStore,
                                  ai.mindconnect.agentrest.service.SessionFileService sessionFileService,
                                  SessionAccess sessionAccess) {
        this.fileStore = fileStore;
        this.sessionFileService = sessionFileService;
        this.sessionAccess = sessionAccess;
    }

    @Operation(tags = "Sessions", summary = "Upload and attach a file to the chat",
            description = "Stores the file, ingests it into the session's vector store "
                    + "and activates vector_search for the agent — one call, "
                    + "Responses-API-style.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadAndAttach(@PathVariable String sessionId,
                                                               @RequestParam("file") MultipartFile file,
                                                               @CurrentUser UserId caller)
            throws IOException {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        StoredFile stored;
        try (InputStream content = file.getInputStream()) {
            stored = fileStore.save(file.getOriginalFilename(), file.getContentType(), content, caller.value());
        }
        return ResponseEntity.ok(toResponse(sessionFileService.attach(id, stored)));
    }

    @Operation(tags = "Sessions", summary = "Attach an already-uploaded file to the chat",
            description = "Same as the multipart variant, for a file already in the file "
                    + "store: body {\"fileId\": \"file-…\"}.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> attachExisting(@PathVariable String sessionId,
                                                              @RequestBody Map<String, String> body,
                                                              @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.WRITE);
        String fileId = body.get("fileId");
        StoredFile stored = fileId == null ? null
                : fileStore.find(FileId.of(fileId)).filter(file -> file.readableBy(caller.value())).orElse(null);
        if (stored == null) {
            return ResponseEntity.badRequest().body(Map.of("error",
                    "Unknown fileId '" + fileId + "' — upload via POST /api/files first."));
        }
        return ResponseEntity.ok(toResponse(sessionFileService.attach(id, stored)));
    }

    @Operation(tags = "Sessions", summary = "List the files attached to a chat",
            description = "One entry per attached file: fileId (file store), name, mediaType, "
                    + "sizeBytes and chunks (searchable chunks; 0 for an image, which goes to "
                    + "the model with the next message instead of into the vector store).")
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> listAttachments(@PathVariable String sessionId,
                                                                     @CurrentUser UserId caller) {
        SessionId id = accessible(sessionId, caller, AccessAction.READ);
        Map<String, Long> chunksByFile = sessionFileService.listAttachments(id);
        var files = sessionFileService.attachments(id).stream()
                .map(f -> {
                    Map<String, Object> entry = new java.util.LinkedHashMap<>();
                    entry.put("fileId", f.id().orElse(null));
                    entry.put("name", f.name());
                    entry.put("mediaType", f.mediaType().orElse(null));
                    entry.put("sizeBytes", f.sizeBytes());
                    entry.put("chunks", f.id().map(chunksByFile::get).orElse(0L));
                    return entry;
                })
                .toList();
        return ResponseEntity.ok(files);
    }

    @Operation(tags = "Sessions", summary = "Detach a file from the chat",
            description = "Removes the file's chunks from the session's vector store and the "
                    + "spooled copy. The file itself stays in the file store.")
    @DeleteMapping
    public ResponseEntity<Void> detach(@PathVariable String sessionId,
                                       @RequestParam("file") String fileIdOrName,
                                       @CurrentUser UserId caller) {
        sessionFileService.deleteAttachment(accessible(sessionId, caller, AccessAction.WRITE), fileIdOrName);
        return ResponseEntity.noContent().build();
    }

    /** The session's id once the caller may do {@code action} with it ({@link SessionAccess#require}). */
    private SessionId accessible(String sessionId, UserId caller, AccessAction action) {
        SessionId id = SessionId.of(sessionId);
        sessionAccess.require(id, caller, action);
        return id;
    }

    private static Map<String, Object> toResponse(
            ai.mindconnect.agentrest.service.SessionFileService.AttachResult result) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("file", result.file());
        response.put("store", result.store());
        response.put("status", result.success() ? "completed" : "failed");
        if (!result.success()) {
            response.put("error", result.message());
        }
        return response;
    }
}
