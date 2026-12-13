package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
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
 * Chat UI composer while a turn runs: says something into the turn, sends it for after the turn, takes back what
 * waits or stops the turn, redrawing what waits on the chat's stream after each change.
 */
@UiEndpoint(name = "RunningTurn", value = RunningTurnUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class RunningTurnUiService {

    public static final String API = "/chat/sessions/{sessionId}";

    private static final Logger log = LoggerFactory.getLogger(RunningTurnUiService.class);

    private final SessionTurnService sessionTurnService;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final SessionOwnership ownership;
    private final ChatStreamPublisher streamPublisher;
    private final ChatTurnControl turnControl;

    public RunningTurnUiService(SessionTurnService sessionTurnService, ChatStreamBusRegistry streamBusRegistry, SessionOwnership ownership,
                                ChatStreamPublisher streamPublisher, ChatTurnControl turnControl) {
        this.sessionTurnService = sessionTurnService;
        this.streamBusRegistry = streamBusRegistry;
        this.ownership = ownership;
        this.streamPublisher = streamPublisher;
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
            boolean withdrawn = sessionTurnService.withdrawMessage(session.id(), messageId);
            log.info("Chat {}: waiting message {} withdrawn={}", sessionId, messageId, withdrawn);
            showWaiting(session.id());
            return UiResponse.patch(UiPatch.of());
        });
    }

    private UiResponse said(String sessionId, Map<String, Object> raw, UserId user, boolean steer) {
        String text = new FormBody(raw).str("message");
        return OwnedChat.answer(ownership, sessionId, user, session -> text == null || text.isBlank()
                ? UiResponse.invalid(null) : said(session.id(), text, steer));
    }

    private UiResponse said(SessionId chat, String text, boolean steer) {
        List<ContentPart> content = List.of(new ContentPart.Text(text));
        boolean steered = steer && sessionTurnService.steer(chat, content) == Steering.ACCEPTED;
        if (!steered) {
            streamBusRegistry.bus(SessionOwnership.channelOf(chat));
            sessionTurnService.submit(chat, content, TurnListener.NOBODY);
        }
        log.info("Chat {}: message {}", chat.value(), steered ? "said into the running turn" : "sent as a turn of its own");
        showWaiting(chat);
        return UiResponse.patch(UiPatch.of());
    }

    private void showWaiting(SessionId chat) {
        streamPublisher.publish(chat, WaitingMessagesComponent.replace(chat, sessionTurnService.getWaitingMessages(chat)));
    }
}
