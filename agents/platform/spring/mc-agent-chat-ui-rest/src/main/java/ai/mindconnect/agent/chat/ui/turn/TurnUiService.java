package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.NotAppliedToast;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiBody;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiQuery;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;

import java.util.Map;

/**
 * Chat UI conversation: sends the caller's message as a turn, answers a turn's questions, regenerates an answer and
 * deletes messages, in the caller's own chat only.
 */
@UiEndpoint(name = "Turn", value = TurnUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class TurnUiService {

    public static final String API = "/chat/api/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatTurnControl turnControl;

    public TurnUiService(SessionOwnership ownership, ChatTurnControl turnControl) {
        this.ownership = ownership;
        this.turnControl = turnControl;
    }

    @UiPost("/chat/stream")
    public UiResponse chatStream(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        SessionId chat = SessionId.of(sessionId);
        String text = new FormBody(raw).str("message");
        if (text == null || text.isBlank()) {
            return UiResponse.invalid(null);
        }
        if (ownership.owned(chat, user).isEmpty()) {
            return UiResponse.notFound();
        }
        turnControl.submit(chat, text);
        return UiResponse.patch(UiPatch.of());
    }

    @UiPost("/interruptions/answer")
    public UiResponse interruptionAnswered(String sessionId, @UiQuery(required = true) String interruptionId,
                                           @UiQuery Boolean approved, @UiQuery Boolean remember,
                                           @UiBody(required = false) Map<String, Object> raw, @UiValue UserId user) {
        SessionId chat = SessionId.of(sessionId);
        if (ownership.owned(chat, user).isEmpty()) {
            return UiResponse.notFound();
        }
        String text = raw == null ? null : new FormBody(raw).str("text");
        turnControl.answer(chat, interruptionId, approved, remember, text);
        return UiResponse.patch(UiPatch.of());
    }

    @UiPost("/messages/{seq}/regenerate")
    public UiResponse regenerate(String sessionId, long seq, @UiValue UserId user) {
        var session = ownership.owned(SessionId.of(sessionId), user);
        if (session.isEmpty()) {
            return UiResponse.notFound();
        }
        try {
            return turnControl.regenerate(session.get(), seq) ? UiResponse.patch(UiPatch.of()) : UiResponse.invalid(null);
        } catch (IllegalStateException turnUnderWay) {
            return UiResponse.patch(NotAppliedToast.of(turnUnderWay));
        }
    }

    @UiDelete("/messages")
    public UiResponse deleteMessages(String sessionId, @UiQuery(required = true) long fromSeq,
                                     @UiQuery(required = true) long toSeq, @UiValue UserId user) {
        var session = ownership.owned(SessionId.of(sessionId), user);
        if (session.isEmpty()) {
            return UiResponse.notFound();
        }
        try {
            return UiResponse.patch(turnControl.deleteMessages(session.get(), fromSeq, toSeq));
        } catch (IllegalStateException turnUnderWay) {
            return UiResponse.patch(NotAppliedToast.of(turnUnderWay));
        }
    }
}
