package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.rest.controller.StoredFileResponse;
import ai.mindconnect.agent.chat.ui.file.ChatFileAccess;
import ai.mindconnect.filestore.domain.StoredFile;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Chat UI on Spring: serves a file the caller's own chat holds, inline and cached for an hour, a header a UI
 * endpoint cannot set; any other file answers 404.
 */
@RestController
public class ChatFileContentController {

    private final ChatFileAccess fileAccess;

    public ChatFileContentController(ChatFileAccess fileAccess) {
        this.fileAccess = fileAccess;
    }

    @GetMapping("/chat/api/sessions/{sessionId}/chat-files/{fileId}/content")
    public ResponseEntity<InputStreamResource> content(@PathVariable("sessionId") String sessionIdValue,
                                                       @PathVariable String fileId,
                                                       @CurrentUser UserId user) throws IOException {
        StoredFile file = fileAccess.find(SessionId.of(sessionIdValue), user, fileId).orElse(null);
        if (file == null) return ResponseEntity.notFound().build();
        return StoredFileResponse.ok(file.name(), file.contentType(), true)
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=3600")
                .body(new InputStreamResource(fileAccess.content(file)));
    }
}
