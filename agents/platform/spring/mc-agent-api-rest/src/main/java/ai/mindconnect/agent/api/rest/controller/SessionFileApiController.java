package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.swagger.v3.oas.annotations.Operation;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.session.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.SessionFileApiService;
import ai.mindconnect.agent.api.service.session.AttachedFile;

/**
 * Attaches files to a chat session, Responses-API-style: multipart for
 * upload+attach in one call, or {@code {"fileId": ...}} for a file already in
 * the store. The work lives in {@link SessionAttachmentService},
 * shared with the chat UI.
 *
 * <p>Every endpoint answers only the session's owner and the namespace's
 * admins — anyone else's session is a 404, like a missing one ({@link SessionFileApiService}). An upload is stored as
 * the caller's file, and a file attached by id must be one the caller may
 * read: attaching puts its content in front of the caller's model.
 */
@RestController
@RequestMapping("/api/sessions/{sessionId}/files")
public class SessionFileApiController {

    private final SessionFileApiService sessionFileApiService;

    public SessionFileApiController(SessionFileApiService sessionFileApiService) {
        this.sessionFileApiService = sessionFileApiService;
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
        try (InputStream content = file.getInputStream()) {
            return ResponseEntity.ok(toResponse(sessionFileApiService.uploadAndAttach(SessionId.of(sessionId),
                    file.getOriginalFilename(), file.getContentType(), content, caller)));
        }
    }

    @Operation(tags = "Sessions", summary = "Attach an already-uploaded file to the chat",
            description = "Same as the multipart variant, for a file already in the file "
                    + "store: body {\"fileId\": \"file-…\"}.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> attachExisting(@PathVariable String sessionId,
                                                              @RequestBody Map<String, String> body,
                                                              @CurrentUser UserId caller) {
        String fileId = body.get("fileId");
        if (fileId == null) {
            return unknownFile(null);
        }
        return sessionFileApiService.attachExisting(SessionId.of(sessionId), fileId, caller)
                .map(result -> ResponseEntity.ok(toResponse(result)))
                .orElseGet(() -> unknownFile(fileId));
    }

    @Operation(tags = "Sessions", summary = "List the files attached to a chat",
            description = "One entry per attached file: fileId (file store), name, mediaType, "
                    + "sizeBytes and chunks (searchable chunks; 0 for an image, which goes to "
                    + "the model with the next message instead of into the vector store).")
    @GetMapping
    public ResponseEntity<List<AttachedFile>> listAttachments(@PathVariable String sessionId,
                                                              @CurrentUser UserId caller) {
        return ResponseEntity.ok(sessionFileApiService.listAttachments(SessionId.of(sessionId), caller));
    }

    @Operation(tags = "Sessions", summary = "Detach a file from the chat",
            description = "Removes the file of that name, as the list gives it, with its chunks in the "
                    + "session's vector store and the spooled copy. The file itself stays in the file store.")
    @DeleteMapping
    public ResponseEntity<Void> detach(@PathVariable String sessionId,
                                       @RequestParam("name") String name,
                                       @CurrentUser UserId caller) {
        sessionFileApiService.detach(SessionId.of(sessionId), name, caller);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<Map<String, Object>> unknownFile(String fileId) {
        return ResponseEntity.badRequest().body(Map.of("error",
                "Unknown fileId '" + fileId + "' — upload via POST /api/files first."));
    }

    private static Map<String, Object> toResponse(SessionAttachmentService.AttachResult result) {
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
