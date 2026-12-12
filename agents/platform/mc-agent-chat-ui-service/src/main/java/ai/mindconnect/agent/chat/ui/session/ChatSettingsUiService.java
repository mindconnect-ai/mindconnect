package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.endpoint.UiValue;

import java.util.Map;

/** Chat UI settings dialog: the agent, model and prompt of the caller's own chat. */
@UiEndpoint(name = "ChatSettings", value = ChatSettingsUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatSettingsUiService {

    public static final String API = "/chat/sessions/{sessionId}/settings";

    private final SessionOwnership ownership;
    private final ChatAgentCopyEditor agentCopyEditor;
    private final ChatShellPage shellPage;
    private final ChatSessionLifecycle lifecycle;

    public ChatSettingsUiService(SessionOwnership ownership, ChatAgentCopyEditor agentCopyEditor, ChatShellPage shellPage,
                                 ChatSessionLifecycle lifecycle) {
        this.ownership = ownership;
        this.agentCopyEditor = agentCopyEditor;
        this.shellPage = shellPage;
        this.lifecycle = lifecycle;
    }

    @UiGet
    public UiResponse settingsDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, agentCopyEditor::settingsDialog);
    }

    @UiPost("/agent")
    public UiResponse settingsAgentPicked(String sessionId, Map<String, Object> raw, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user,
                session -> agentCopyEditor.settingsAgentPicked(session, new FormBody(raw == null ? Map.of() : raw)));
    }

    @UiPost
    public UiResponse applySettings(String sessionId, Map<String, Object> raw, @UiValue UserId user,
                                    UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user, session -> {
            var applied = agentCopyEditor.applySettings(session, new FormBody(raw));
            return shellPage.page(applied, lifecycle.chats(user), ChatShellComponent.History.CHAT,
                    ChatVisitTracker.remember(uiSession, applied.id()));
        });
    }
}
