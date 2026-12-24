package ai.mindconnect.agent.api.rest.controller;

import java.io.IOException;
import java.util.List;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.file.FileApiService;
import ai.mindconnect.agent.api.service.file.FileUsageView;
import ai.mindconnect.agent.api.service.file.FileView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;

/**
 * Files API, OpenAI-style: upload once, reference the returned id from chats
 * and vector stores. Pure storage — associations (which session, which store)
 * live at their own endpoints.
 *
 * <p>A file belongs to the caller who uploaded it, its
 * {@link StoredFile#creator() creator}:
 * <ul>
 *   <li>the list holds the caller's own files and nothing else;</li>
 *   <li>metadata and content by id answer the creator, and for a file
 *       without a creator whoever holds its id ({@link StoredFile#readableBy}),
 *       because chats and transcripts reference those by id; such a file is
 *       never listed;</li>
 *   <li>only the creator deletes, so a file without a creator is not
 *       deleted through this API.</li>
 * </ul>
 * Anything else — someone else's file, an id that does not exist — answers
 * 404, and the two are indistinguishable on purpose.
 */
@Tag(name = "Files", description = "File storage, OpenAI-style: upload once, reference "
        + "the returned id from chat sessions and vector stores. A file belongs to the caller "
        + "who uploaded it.")
@RestController
@RequestMapping("/api/files")
public class FileApiController {

    private final FileApiService fileApiService;

    public FileApiController(ManagementRuntime runtime) {
        this.fileApiService = new FileApiService(runtime.get(FileStore.class), runtime);
    }

    @Operation(summary = "Upload a file",
            description = "Stores the file as the caller's and returns its metadata; the id is "
                    + "the handle for chat attach (POST /api/sessions/{id}/attachments) and vector-store "
                    + "ingestion (POST /api/vector-stores/stores/{name}/ingest).")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public FileView upload(@RequestParam("file") MultipartFile file)
            throws IOException {
        try (var content = file.getInputStream()) {
            return FileView.of(fileApiService.upload(file.getOriginalFilename(), file.getContentType(), content));
        }
    }

    @Operation(summary = "List the caller's files")
    @GetMapping
    public ApiList<FileView> getFiles() {
        return ApiList.of(fileApiService.getFiles().stream().map(FileView::of).toList());
    }

    @Operation(summary = "Get file metadata")
    @GetMapping("/{id}")
    public FileView getFile(@PathVariable String id) {
        return fileApiService.findFile(id).map(FileView::of).orElseThrow(() -> notFound(id));
    }

    @Operation(summary = "Where a file is used",
            description = "{chats, stores}: the caller's chats that have the file attached or indexed, each "
                    + "{id, title}, and the names of the vector stores the caller may read that list it. Ask "
                    + "before deleting a file: a chat or store that lists it loses it.")
    @GetMapping("/{id}/usage")
    public FileUsageView usage(@PathVariable String id) {
        return fileApiService.usage(id).orElseThrow(() -> notFound(id));
    }

    @Operation(summary = "Download the file content")
    @GetMapping("/{id}/content")
    public ResponseEntity<InputStreamResource> content(@PathVariable String id)
            throws IOException {
        return fileApiService.content(id)
                .map(found -> StoredFileResponse.ok(found.file().name(), found.file().contentType(), false)
                        .body(new InputStreamResource(found.content())))
                .orElseThrow(() -> notFound(id));
    }

    @Operation(summary = "Delete a file",
            description = "Removes the caller's stored file; 404 for a file the caller did not "
                    + "upload. Chunks already ingested into vector stores stay.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable String id) throws IOException {
        if (!fileApiService.delete(id)) throw notFound(id);
        return ResponseEntity.noContent().build();
    }

    /** Someone else's file answers as one that does not exist. */
    private static NotFoundException notFound(String id) {
        return new NotFoundException("There is no file " + id);
    }
}
