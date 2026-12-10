package ai.mindconnect.chatui.ui.controller;

import java.util.List;
import java.util.Map;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agentrest.auth.CurrentUser;
import ai.mindconnect.agentrest.service.SessionTurns;
import ai.mindconnect.chatui.service.SessionOwnership;
import ai.mindconnect.chatui.service.SessionStreams;
import ai.mindconnect.chatui.ui.component.WaitingMessagesComponent;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the chat does while a turn runs, beside Stop: say something into the turn (Send), send it for
 * after the turn (Send after this turn), take back what waits, and branch off into a child session.
 *
 * <p>What waits is drawn on the session's stream after every change, so every page of the chat shows
 * the same list ({@link WaitingMessagesComponent}); the turn's drawing redraws it as the turn takes
 * messages up. The responses draw nothing.
 */
@RestController
@RequestMapping("/chat/api/sessions/{sessionId}")
public class RunningTurnUiController {

    private static final Logger log = LoggerFactory.getLogger(RunningTurnUiController.class);

    private final SessionManagement sessionManagement;
    private final SessionTurns sessionTurns;
    private final SessionStreams sessionStreams;
    private final ObjectMapper objectMapper;
    private final ChatUiController chatUi;

    public RunningTurnUiController(SessionManagement sessionManagement, SessionTurns sessionTurns,
                                   SessionStreams sessionStreams, ObjectMapper objectMapper, ChatUiController chatUi) {
        this.sessionManagement = sessionManagement;
        this.sessionTurns = sessionTurns;
        this.sessionStreams = sessionStreams;
        this.objectMapper = objectMapper;
        this.chatUi = chatUi;
    }

    /**
     * Says the composer's text into the running turn; with no turn running any more it is sent as
     * the next turn, as Send does in an idle chat.
     */
    @PostMapping("/steer")
    public ResponseEntity<UiPatch> steer(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return said(sessionIdValue, raw, user, true);
    }

    /** Sends the composer's text for after the running turn: a follow-up, its own turn once this one ended. */
    @PostMapping("/queue")
    public ResponseEntity<UiPatch> queue(@PathVariable("sessionId") String sessionIdValue,
                                         @RequestBody Map<String, Object> raw, @CurrentUser UserId user) {
        return said(sessionIdValue, raw, user, false);
    }

    /** Takes a waiting message back; one already taken up stays what it became. */
    @DeleteMapping("/waiting-messages/{messageId}")
    public ResponseEntity<UiPatch> withdrawMessage(@PathVariable("sessionId") String sessionIdValue,
                                                   @PathVariable("messageId") String messageId,
                                                   @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (SessionOwnership.owned(sessionManagement, sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        boolean withdrawn = sessionTurns.withdrawMessage(sessionId, messageId);
        log.info("Chat {}: waiting message {} withdrawn={}", sessionId.value(), messageId, withdrawn);
        showWaiting(sessionId);
        return ResponseEntity.ok(UiPatch.of());
    }

    /**
     * A child session with everything said so far, opened in its place; the running turn goes on
     * here, and goes along in the child as far as it got.
     */
    @PostMapping("/fork-as-child")
    public ResponseEntity<UiPage> branchOff(@PathVariable("sessionId") String sessionIdValue,
                                            @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (SessionOwnership.owned(sessionManagement, sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        ManagedSession child = sessionManagement.forkAsChild(sessionId);
        log.info("Chat {} branched off into {}", sessionId.value(), child.id().value());
        return chatUi.getSession(child.id().value(), user);
    }

    private ResponseEntity<UiPatch> said(String sessionIdValue, Map<String, Object> raw, UserId user, boolean steer) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        String text = new FormBody(raw).str("message");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        if (SessionOwnership.owned(sessionManagement, sessionId, user).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        List<ContentPart> content = List.of(new ContentPart.Text(text));
        boolean steered = steer && sessionTurns.steer(sessionId, content) == Steering.ACCEPTED;
        if (!steered) {
            // Its stream first, so the session's watch hears a turn this starts from its beginning.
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
