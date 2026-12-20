package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandCatalog;
import ai.mindconnect.agent.chat.ui.command.ChatInput;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiDelete;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

import java.util.Map;

/**
 * Chat UI composer while a turn runs: says something into the turn, sends it for after the turn, takes back what
 * waits or stops the turn, redrawing what waits on the chat's stream after each change. A command waits for the
 * turn's end: it is answered with a note, not run.
 */
@UiEndpoint(name = "RunningTurn", value = RunningTurnUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class RunningTurnUiService {

    public static final String API = "/chat/sessions/{sessionId}";

    private final SessionOwnership ownership;
    private final ChatTurnControl turnControl;
    private final ChatCommandCatalog commandCatalog;

    public RunningTurnUiService(SessionOwnership ownership, ChatTurnControl turnControl,
                                ChatCommandCatalog commandCatalog) {
        this.ownership = ownership;
        this.turnControl = turnControl;
        this.commandCatalog = commandCatalog;
    }

    @UiDelete("/chat")
    public UiResponse cancel(String sessionId, @UiValue UserId user) {
        return OwnedChat.opened(ownership, sessionId, user, chat -> turnControl.cancel(chat)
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
        return OwnedChat.opened(ownership, sessionId, user, chat -> {
            turnControl.withdrawMessage(chat, messageId);
            return UiResponse.patch(UiPatch.of());
        });
    }

    private UiResponse said(String sessionId, Map<String, Object> raw, UserId user, boolean steer) {
        String text = new FormBody(raw).str("message");
        return OwnedChat.opened(ownership, sessionId, user, chat -> {
            if (text == null || text.isBlank()) {
                return UiResponse.invalid(null);
            }
            return switch (commandCatalog.resolve(chat, text)) {
                case ChatInput.Command typed -> UiResponse.patch(UiPatch.of().toast(
                        UiToast.info(typed.command().name() + " is available once the turn has ended.")
                                .title(ChatCommand.GROUP)));
                case ChatInput.Skill named -> said(chat, named.message(), steer);
                case ChatInput.Message message -> said(chat, message.text(), steer);
            };
        });
    }

    private UiResponse said(ManagedSessionHandle chat, String text, boolean steer) {
        turnControl.say(chat, text, steer);
        return UiResponse.patch(UiPatch.of());
    }
}
