package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Chat UI on Spring: what the chat does beside Stop while a turn runs — say something into it, send it for
 * after it, take back what waits, branch off — redrawing what waits on the chat's stream after each change.
 */
@RestController
@RequestMapping("/chat/api/sessions/{sessionId}")
public class RunningTurnUiController {

    private static final Logger log = LoggerFactory.getLogger(RunningTurnUiController.class);

    private final SessionManagement sessionManagement;
    private final SessionTurns sessionTurns;
    private final SessionStreams sessionStreams;
    private final ObjectMapper objectMapper;
    private final SessionOwnership ownership;
    private final ChatShellPage shellPage;

    public RunningTurnUiController(SessionManagement sessionManagement, SessionTurns sessionTurns,
                                   SessionStreams sessionStreams, ObjectMapper objectMapper,
                                   SessionOwnership ownership, ChatShellPage shellPage) {
        this.sessionManagement = sessionManagement;
        this.sessionTurns = sessionTurns;
        this.sessionStreams = sessionStreams;
        this.objectMapper = objectMapper;
        this.ownership = ownership;
        this.shellPage = shellPage;
    }

    @PostMapping("/steer")
    public ResponseEntity<UiPatch> steer(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return said(sessionIdValue, raw, user, true);
    }

    @PostMapping("/queue")
    public ResponseEntity<UiPatch> queue(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return said(sessionIdValue, raw, user, false);
    }

    @DeleteMapping("/waiting-messages/{messageId}")
    public ResponseEntity<UiPatch> withdrawMessage(@PathVariable("sessionId") String sessionIdValue,
                                                   @PathVariable("messageId") String messageId,
                                                   @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        boolean withdrawn = sessionTurns.withdrawMessage(sessionId, messageId);
        log.info("Chat {}: waiting message {} withdrawn={}", sessionId.value(), messageId, withdrawn);
        showWaiting(sessionId);
        return ResponseEntity.ok(UiPatch.of());
    }

    @PostMapping("/fork-as-child")
    public ResponseEntity<UiPage> branchOff(@PathVariable("sessionId") String sessionIdValue,
                                            @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        ManagedSession child = sessionManagement.forkAsChild(sessionId);
        log.info("Chat {} branched off into {}", sessionId.value(), child.id().value());
        return ownership.owned(child.id(), user)
                .map(owned -> ResponseEntity.ok(shellPage.page(owned, shellPage.historyOf(user, owned),
                        ChatShellComponent.History.CHAT, ShownChat.remember(owned.id()))))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private ResponseEntity<UiPatch> said(String sessionIdValue, Map<String, Object> raw, UserId user, boolean steer) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        String text = new FormBody(raw).str("message");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        if (ownership.owned(sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        List<ContentPart> content = List.of(new ContentPart.Text(text));
        boolean steered = steer && sessionTurns.steer(sessionId, content) == Steering.ACCEPTED;
        if (!steered) {
            sessionStreams.bus(SessionOwnership.channelOf(sessionId));
            sessionTurns.submit(sessionId, content, TurnListener.NOBODY);
        }
        log.info("Chat {}: message {}", sessionId.value(), steered ? "said into the running turn" : "sent as a turn of its own");
        showWaiting(sessionId);
        return ResponseEntity.ok(UiPatch.of());
    }

    private void showWaiting(SessionId sessionId) {
        try {
            sessionStreams.bus(SessionOwnership.channelOf(sessionId)).publish("patch", objectMapper.writeValueAsString(
                    WaitingMessagesComponent.replace(sessionId, sessionTurns.getWaitingMessages(sessionId))));
        } catch (JsonProcessingException e) {
            log.warn("Could not draw what waits in chat {}", sessionId.value(), e);
        }
    }
}
