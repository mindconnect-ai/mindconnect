package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.chat.ui.stream.SessionStreams;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Chat UI composer while a turn runs: says something into the turn, sends it for after the turn or takes back
 * what waits, redrawing what waits on the chat's stream after each change.
 */
@UiEndpoint(name = "RunningTurn", value = RunningTurnUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class RunningTurnUiService {

    public static final String API = "/chat/api/sessions/{sessionId}";

    private static final Logger log = LoggerFactory.getLogger(RunningTurnUiService.class);

    private final SessionTurns sessionTurns;
    private final SessionStreams sessionStreams;
    private final SessionOwnership ownership;
    private final ChatDrawer drawer;

    public RunningTurnUiService(SessionTurns sessionTurns, SessionStreams sessionStreams, SessionOwnership ownership,
                                ChatDrawer drawer) {
        this.sessionTurns = sessionTurns;
        this.sessionStreams = sessionStreams;
        this.ownership = ownership;
        this.drawer = drawer;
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
        SessionId chat = SessionId.of(sessionId);
        if (ownership.owned(chat, user).isEmpty()) {
            return UiResponse.notFound();
        }
        boolean withdrawn = sessionTurns.withdrawMessage(chat, messageId);
        log.info("Chat {}: waiting message {} withdrawn={}", chat.value(), messageId, withdrawn);
        showWaiting(chat);
        return UiResponse.patch(UiPatch.of());
    }

    private UiResponse said(String sessionId, Map<String, Object> raw, UserId user, boolean steer) {
        SessionId chat = SessionId.of(sessionId);
        String text = new FormBody(raw).str("message");
        if (text == null || text.isBlank()) {
            return UiResponse.invalid(null);
        }
        if (ownership.owned(chat, user).isEmpty()) {
            return UiResponse.notFound();
        }
        List<ContentPart> content = List.of(new ContentPart.Text(text));
        boolean steered = steer && sessionTurns.steer(chat, content) == Steering.ACCEPTED;
        if (!steered) {
            sessionStreams.bus(SessionOwnership.channelOf(chat));
            sessionTurns.submit(chat, content, TurnListener.NOBODY);
        }
        log.info("Chat {}: message {}", chat.value(), steered ? "said into the running turn" : "sent as a turn of its own");
        showWaiting(chat);
        return UiResponse.patch(UiPatch.of());
    }

    private void showWaiting(SessionId chat) {
        drawer.publish(chat, WaitingMessagesComponent.replace(chat, sessionTurns.getWaitingMessages(chat)));
    }
}
