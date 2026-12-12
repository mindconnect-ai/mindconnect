package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.controller.StoredFileResponse;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.chat.ui.component.ChatAttachmentsComponent;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.filestore.domain.FileId;
import ai.mindconnect.filestore.domain.StoredFile;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

/**
 * Chat UI: attaches files to the caller's own chat, removes them and serves the images its messages show;
 * a chat that is not the caller's answers 404.
 */
@RestController
@RequestMapping("/chat/api/sessions/{sessionId}/chat-files")
public class ChatFilesUiController {

    private final FileStore fileStore;
    private final SessionFileService sessionFileService;
    private final SessionManagement sessionManagement;
    private final SessionOwnership ownership;
    private final ChatComposer composer;

    public ChatFilesUiController(FileStore fileStore, SessionFileService sessionFileService,
                                 SessionManagement sessionManagement, SessionOwnership ownership,
                                 ChatComposer composer) {
        this.fileStore = fileStore;
        this.sessionFileService = sessionFileService;
        this.sessionManagement = sessionManagement;
        this.ownership = ownership;
        this.composer = composer;
    }

    @GetMapping("/{fileId}/content")
    public ResponseEntity<InputStreamResource> content(
            @PathVariable("sessionId") String sessionIdValue, @PathVariable String fileId,
            @CurrentUser UserId user) throws IOException {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (!referencedBySession(sessionId, user, fileId)) {
            return ResponseEntity.notFound().build();
        }
        StoredFile file = fileStore.find(FileId.of(fileId)).orElse(null);
        if (file == null) return ResponseEntity.notFound().build();
        return StoredFileResponse.ok(file.name(), file.contentType(), true)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(new InputStreamResource(fileStore.content(FileId.of(fileId))));
    }

    private boolean referencedBySession(SessionId sessionId, UserId user, String fileId) {
        var session = ownership.owned(sessionId, user).orElse(null);
        if (session == null) return false;
        if (session.attachments().stream().anyMatch(f -> f.id().filter(fileId::equals).isPresent())) return true;
        return sessionManagement.getMessages(sessionId).stream()
                .flatMap(m -> m.message().content().stream())
                .map(part -> part instanceof ContentPart.Image image ? image.source()
                        : part instanceof ContentPart.Document document ? document.source() : null)
                .anyMatch(source -> source instanceof ContentPart.MediaSource.FileId file
                        && fileId.equals(file.fileId()));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UiPatch attach(@PathVariable("sessionId") String sessionIdValue,
                          @RequestParam("chat-attach") List<MultipartFile> files,
                          @CurrentUser UserId user) throws IOException {
        SessionId sessionId = SessionId.of(sessionIdValue);
        requireOwned(sessionId, user);
        UiPatch patch = UiPatch.of();
        for (MultipartFile file : files) {
            StoredFile stored;
            try (InputStream content = file.getInputStream()) {
                stored = fileStore.save(file.getOriginalFilename(), file.getContentType(), content, user.value());
            }
            SessionFileService.AttachResult result = sessionFileService.attach(sessionId, stored);
            patch.toast(result.success()
                    ? UiToast.success(result.message()).title("File attached")
                    : UiToast.error(result.message()).title("Attach failed"));
        }
        attachmentsPanels(sessionId).forEach(patch::patch);
        patch.patch(composer.refresh(sessionId));
        return patch;
    }

    private List<UiPatch.Operation> attachmentsPanels(SessionId sessionId) {
        var files = sessionFileService.attachments(sessionId);
        var chunks = sessionFileService.listAttachments(sessionId);
        return Arrays.stream(ChatAttachmentsComponent.Kind.values())
                .map(kind -> UiPatch.Operation.replace(kind.panelId(),
                        ChatAttachmentsComponent.node(sessionId, kind, files, chunks)))
                .toList();
    }

    @DeleteMapping
    public UiPatch remove(@PathVariable("sessionId") String sessionIdValue, @RequestParam("file") String fileName,
                          @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        requireOwned(sessionId, user);
        sessionFileService.deleteAttachment(sessionId, fileName);
        UiPatch patch = UiPatch.of();
        attachmentsPanels(sessionId).forEach(patch::patch);
        return patch
                .patch(composer.refresh(sessionId))
                .toast(UiToast.success("Removed from the conversation.").title("File removed"));
    }

    private void requireOwned(SessionId sessionId, UserId user) {
        if (ownership.owned(sessionId, user).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }
}
