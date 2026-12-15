package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import org.springframework.http.HttpStatus;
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
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService;
import ai.mindconnect.agent.api.service.session.SessionFileApiService;
import ai.mindconnect.agent.api.service.session.AttachedFile;
import ai.mindconnect.agent.api.service.session.AttachFileRequest;
import ai.mindconnect.agent.management.attachment.SessionAttachmentService.Indexing;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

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

    public SessionFileApiController(ManagementRuntime runtime) {
        this.sessionFileApiService = new SessionFileApiService(runtime);
    }

    @Operation(tags = "Sessions", summary = "Upload and attach a file to the chat",
            description = "Stores the file, copies it into the session's directory and switches on the file and "
                    + "document tools for the agent — one call, Responses-API-style. The optional field "
                    + "indexing decides whether a document is also ingested into the session's vector store "
                    + "and vector_search activated (recommended for large files): search_index does, none does "
                    + "not and needs no embedding model, and the default as_agent does what the session's agent "
                    + "says for uploads (not indexed unless the agent is set to). Where the ingestion fails the "
                    + "file stays attached and message says why it is not in the search index; store is then "
                    + "null. An attach that fails answers 500 (failed) and leaves nothing attached; 503 "
                    + "(not_configured) where the application has no attachments.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadAndAttach(@PathVariable String sessionId,
                                                               @RequestParam("file") MultipartFile file,
                                                               @RequestParam(value = "indexing",
                                                                       defaultValue = "as_agent") String indexing)
            throws IOException {
        Indexing how = WireJson.wireValue(Indexing.class, indexing);
        try (InputStream content = file.getInputStream()) {
            return attached(sessionFileApiService.uploadAndAttach(SessionId.of(sessionId),
                    file.getOriginalFilename(), file.getContentType(), content, how));
        }
    }

    @Operation(tags = "Sessions", summary = "Attach an already-uploaded file to the chat",
            description = "Same as the multipart variant, for a file already in the file "
                    + "store: body {\"fileId\": \"file-…\", \"indexing\": \"search_index\"}, indexing optional "
                    + "and as_agent by default. A file the caller may not read answers 404, like one that does not "
                    + "exist.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> attachExisting(@PathVariable String sessionId,
                                              @RequestBody AttachFileRequest body) {
        String fileId = body.fileId();
        if (fileId == null) {
            throw new IllegalArgumentException("A fileId is needed — upload via POST /api/files first.");
        }
        return attached(sessionFileApiService.attachExisting(SessionId.of(sessionId), fileId, body.indexing())
                .orElseThrow(() -> new NoSuchElementException("There is no file " + fileId)));
    }

    @Operation(tags = "Sessions", summary = "List the files attached to a chat",
            description = "One entry per attached file: fileId (file store), name, mediaType, "
                    + "sizeBytes, indexed (whether it is in the session's search index; never an image, "
                    + "which goes to the model with the next message) and chunks (searchable chunks; 0 for a "
                    + "file that is not indexed).")
    @GetMapping
    public ApiList<AttachedFile> listAttachments(@PathVariable String sessionId) {
        return ApiList.of(sessionFileApiService.listAttachments(SessionId.of(sessionId)));
    }

    @Operation(tags = "Sessions", summary = "Detach a file from the chat",
            description = "Removes the file of that name, as the list gives it, with its chunks in the "
                    + "session's vector store and the spooled copy. The file itself stays in the file store.")
    @DeleteMapping
    public ResponseEntity<Void> detach(@PathVariable String sessionId,
                                       @RequestParam("name") String name) {
        sessionFileApiService.detach(SessionId.of(sessionId), name);
        return ResponseEntity.noContent().build();
    }

    /** The attached file; an attach that failed is the server's failure, with its reason. */
    private static Map<String, Object> attached(SessionAttachmentService.AttachResult result) {
        if (!result.success()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, result.message());
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("file", result.file());
        response.put("store", result.store());
        response.put("status", "completed");
        response.put("message", result.message());
        return response;
    }
}
