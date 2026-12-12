package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.chat.ui.component.ChatRenameComponent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.DialogPatch;
import ai.mindconnect.agent.ui.shared.FormBody;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiEndpoint;
import ai.mindconnect.ui.endpoint.UiGet;
import ai.mindconnect.ui.endpoint.UiPost;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.endpoint.UiValue;
import ai.mindconnect.ui.model.UiPage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/** Chat UI: the chat shell — opens, starts, renames, deletes and branches off the caller's own chats. */
@UiEndpoint(name = "ChatSession", value = ChatSessionUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatSessionUiService {

    public static final String API = "/chat/api";

    private static final Logger log = LoggerFactory.getLogger(ChatSessionUiService.class);

    private final SessionOwnership ownership;
    private final ChatShellPage shellPage;
    private final ChatAgentEdit agentEdit;
    private final SessionManagement sessionManagement;

    public ChatSessionUiService(SessionOwnership ownership, ChatShellPage shellPage, ChatAgentEdit agentEdit,
                                SessionManagement sessionManagement) {
        this.ownership = ownership;
        this.shellPage = shellPage;
        this.agentEdit = agentEdit;
        this.sessionManagement = sessionManagement;
    }

    @UiGet
    public UiPage home(@UiValue UserId user, UiSession uiSession) {
        var sessions = shellPage.chats(user);
        var latest = ChatLanding.pick(sessions, ShownChat.last(uiSession), shellPage::written)
                .flatMap(id -> ownership.owned(id, user));
        return latest.isEmpty() ? shellPage.emptyPage() : shell(latest.get(), sessions, uiSession);
    }

    @UiPost("/sessions")
    public UiPage createSession(@UiValue UserId user, UiSession uiSession) {
        return shell(shellPage.create(user), shellPage.chats(user), uiSession);
    }

    @UiGet("/sessions/{sessionId}")
    public UiResponse getSession(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user,
                session -> shell(session, shellPage.historyOf(user, session), uiSession));
    }

    @UiPost("/agents/{agentId}/sessions")
    public UiResponse startSession(String agentId, @UiValue UserId user, UiSession uiSession) {
        return UiResponse.page(shellPage.start(AgentId.of(agentId), user, ManagedSession.CHAT)
                .map(session -> shell(session, shellPage.historyOf(user, session), uiSession)));
    }

    @UiGet("/sessions/{sessionId}/rename")
    public UiResponse renameDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> DialogPatch.open(ChatShellComponent.DIALOG_ID,
                ChatRenameComponent.TITLE, ChatRenameComponent.form(session.id(), session.title().orElse(null))));
    }

    @UiPost("/sessions/{sessionId}/rename")
    public UiResponse rename(String sessionId, Map<String, Object> raw, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user, session -> shell(
                shellPage.rename(session.id(), new FormBody(raw).str("title")), shellPage.chats(user), uiSession));
    }

    @UiPost("/sessions/{sessionId}/delete")
    public UiResponse deleteSession(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user, session -> shell(
                shellPage.deleteToNewest(session.id(), user), shellPage.chats(user), uiSession));
    }

    @UiPost("/sessions/{sessionId}/start-on-current-agent")
    public UiResponse startOnCurrentAgent(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return UiResponse.page(ownership.owned(SessionId.of(sessionId), user)
                .flatMap(agentEdit::continueOnCurrentAgent)
                .map(forked -> shell(forked, shellPage.historyOf(user, forked), uiSession)));
    }

    @UiPost("/sessions/{sessionId}/fork-as-child")
    public UiResponse branchOff(String sessionId, @UiValue UserId user, UiSession uiSession) {
        SessionId parent = SessionId.of(sessionId);
        if (ownership.owned(parent, user).isEmpty()) {
            return UiResponse.notFound();
        }
        ManagedSession child = sessionManagement.forkAsChild(parent);
        log.info("Chat {} branched off into {}", parent.value(), child.id().value());
        return UiResponse.page(ownership.owned(child.id(), user)
                .map(owned -> shell(owned, shellPage.historyOf(user, owned), uiSession)));
    }

    UiPage shell(ManagedSession session, List<ManagedSession> sessions, UiSession uiSession) {
        return shellPage.page(session, sessions, ChatShellComponent.History.CHAT,
                ShownChat.remember(uiSession, session.id()));
    }
}
