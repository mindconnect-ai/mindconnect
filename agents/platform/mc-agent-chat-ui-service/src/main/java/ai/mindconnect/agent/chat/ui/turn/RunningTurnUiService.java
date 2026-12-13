package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Map;

/**
 * Chat UI composer while a turn runs: says something into the turn, sends it for after the turn, takes back what
 * waits or stops the turn, redrawing what waits on the chat's stream after each change.
 */
@UiEndpoint(name = "RunningTurn", value = RunningTurnUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class RunningTurnUiService {

    public static final String API = "/chat/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatTurnControl turnControl;

    public RunningTurnUiService(SessionOwnership ownership, ChatTurnControl turnControl) {
        this.ownership = ownership;
        this.turnControl = turnControl;
    }

    @UiDelete("/chat")
    public UiResponse cancel(String sessionId, @UiValue UserId user) {
        return OwnedChat.answer(ownership, sessionId, user, session -> turnControl.cancel(session.id())
                ? UiResponse.done() : UiResponse.notFound());
    }

    @UiPost("/steer")
    public UiResponse steer(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return said(sessionId, raw, user, true);
    }

    @UiPost("/queue")
    public UiResponse queue(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return said(sessionId, raw, user, false);
    }

    @UiDelete("/waiting-messages/{messageId}")
    public UiResponse withdrawMessage(String sessionId, String messageId, @UiValue UserId user) {
        return OwnedChat.answer(ownership, sessionId, user, session -> {
            turnControl.withdrawMessage(session.id(), messageId);
            return UiResponse.patch(UiPatch.of());
        });
    }

    private UiResponse said(String sessionId, Map<String, Object> raw, UserId user, boolean steer) {
        String text = new FormBody(raw).str("message");
        return OwnedChat.answer(ownership, sessionId, user, session -> {
            if (text == null || text.isBlank()) {
                return UiResponse.invalid(null);
            }
            turnControl.say(session.id(), text, steer);
            return UiResponse.patch(UiPatch.of());
        });
    }
}
