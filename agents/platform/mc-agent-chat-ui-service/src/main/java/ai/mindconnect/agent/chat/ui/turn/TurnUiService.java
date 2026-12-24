package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.chat.ui.command.ChatCommandCatalog;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.command.ChatInput;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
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
 * Chat UI conversation: sends the caller's message as a turn or runs the command it names, answers a turn's
 * questions, regenerates an answer and deletes messages, in the caller's own chat only.
 */
@UiEndpoint(name = "Turn", value = TurnUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class TurnUiService {

    public static final String API = "/chat/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatTurnControl turnControl;
    private final ChatCommandCatalog commandCatalog;

    public TurnUiService(SessionOwnership ownership, ChatTurnControl turnControl, ChatCommandCatalog commandCatalog) {
        this.ownership = ownership;
        this.turnControl = turnControl;
        this.commandCatalog = commandCatalog;
    }

    @UiPost("/messages")
    public UiResponse submit(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        String text = new FormBody(raw).str("message");
        return OwnedChat.opened(ownership, sessionId, user, chat -> {
            if (text == null || text.isBlank()) {
                return UiResponse.invalid(null);
            }
            return switch (commandCatalog.resolve(chat, text)) {
                case ChatInput.Command typed ->
                        typed.command().run(new ChatCommandRequest(chat, typed.argument(), user));
                case ChatInput.Skill named -> submitted(chat, named.message());
                case ChatInput.Message message -> submitted(chat, message.text());
            };
        });
    }

    private UiResponse submitted(ManagedSessionHandle chat, String text) {
        turnControl.submit(chat, text);
        return UiResponse.patch(UiPatch.of());
    }

    @UiPost("/interruptions/answer")
    public UiResponse answerInterruption(String sessionId, @UiQuery(required = true) String interruptionId,
                                           @UiQuery Boolean approved, @UiQuery Boolean remember,
                                           @UiBody(required = false) Map<String, Object> raw, @UiValue UserId user) {
        String text = raw == null ? null : new FormBody(raw).str("text");
        return OwnedChat.opened(ownership, sessionId, user, chat -> {
            turnControl.answer(chat, interruptionId, approved, remember, text);
            return UiResponse.patch(UiPatch.of());
        });
    }

    @UiPost("/messages/{seq}/regenerate")
    public UiResponse regenerate(String sessionId, long seq, @UiValue UserId user) {
        return OwnedChat.opened(ownership, sessionId, user, chat -> {
            try {
                return turnControl.regenerate(chat, seq) ? UiResponse.patch(UiPatch.of()) : UiResponse.invalid(null);
            } catch (IllegalStateException turnUnderWay) {
                return UiResponse.patch(NotAppliedToast.of(turnUnderWay));
            }
        });
    }

    @UiDelete("/messages")
    public UiResponse deleteMessages(String sessionId, @UiQuery(required = true) long fromSeq,
                                     @UiQuery(required = true) long toSeq, @UiValue UserId user) {
        return OwnedChat.opened(ownership, sessionId, user, chat -> {
            try {
                return UiResponse.patch(turnControl.deleteMessages(chat, fromSeq, toSeq));
            } catch (IllegalStateException turnUnderWay) {
                return UiResponse.patch(NotAppliedToast.of(turnUnderWay));
            }
        });
    }
}
