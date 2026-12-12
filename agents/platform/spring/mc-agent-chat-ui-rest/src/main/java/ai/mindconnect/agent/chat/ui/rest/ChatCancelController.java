package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.rest.auth.CurrentUser;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** Chat UI on Spring: stops the turn of the caller's own chat and answers 204, which a UI endpoint cannot. */
@RestController
public class ChatCancelController {

    private final SessionOwnership ownership;
    private final ChatTurnControl turnControl;

    public ChatCancelController(SessionOwnership ownership, ChatTurnControl turnControl) {
        this.ownership = ownership;
        this.turnControl = turnControl;
    }

    @DeleteMapping("/chat/api/sessions/{sessionId}/chat")
    public ResponseEntity<Void> cancelChat(@PathVariable("sessionId") String sessionIdValue,
                                           @CurrentUser UserId user) {
        SessionId sessionId = SessionId.of(sessionIdValue);
        if (ownership.owned(sessionId, user).isEmpty()) return ResponseEntity.notFound().build();
        return turnControl.cancel(sessionId) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }
}
