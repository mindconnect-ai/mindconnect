package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.rest.controller.StoredFileResponse;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.chat.service.SessionOwnership;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.UserId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What a tool returned, whole, as a file: a tool card draws only the
 * beginning of a long result. A session that is not the caller's answers 404.
 */
@RestController
public class ToolResultDownloadController {

    private static final String PATH = "/chat/api/sessions/{sessionId}/tool-results/{messageId}";

    private final SessionManagement sessionManagement;
    private final SessionOwnership ownership;

    public ToolResultDownloadController(PluginRegistry registry, SessionOwnership ownership) {
        this.sessionManagement = registry.get(SessionManagement.class);
        this.ownership = ownership;
    }

    /** {@code null} for a message without an id. */
    public static String url(SessionId sessionId, String messageId) {
        return sessionId == null || messageId == null ? null
                : PATH.replace("{sessionId}", sessionId.value()).replace("{messageId}", messageId);
    }

    @GetMapping(PATH)
    public ResponseEntity<byte[]> download(@PathVariable("sessionId") String sessionIdValue,
                                           @PathVariable String messageId,
                                           @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return sessionManagement.getMessages(SessionId.of(sessionIdValue)).stream()
                .filter(message -> messageId.equals(message.id()))
                .map(ManagedMessage::message)
                .filter(message -> message.type() == TurnMessage.Type.TOOL_RESULT)
                .findFirst()
                .map(result -> StoredFileResponse.ok(fileName(result),
                                new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8).toString(), false)
                        .body(result.text().getBytes(StandardCharsets.UTF_8)))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /** Named after the tool, so several downloads of one chat can be told apart. */
    private static String fileName(TurnMessage result) {
        String tool = result.metadata().get("toolName") instanceof String name ? name : "tool";
        return tool.replaceAll("[^A-Za-z0-9_.-]", "_") + "-result-" + result.id().replaceAll("[^A-Za-z0-9_.-]", "_")
                + ".txt";
    }
}
