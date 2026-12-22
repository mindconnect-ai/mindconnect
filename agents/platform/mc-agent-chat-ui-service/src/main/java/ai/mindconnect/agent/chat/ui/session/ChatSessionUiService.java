package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.common.OwnedChat;
import ai.mindconnect.agent.chat.ui.component.ChatRenameComponent;
import ai.mindconnect.agent.chat.ui.component.ChatSection;
import ai.mindconnect.agent.chat.ui.component.ChatSectionComponent;
import ai.mindconnect.agent.chat.ui.component.ChatSectionRenameComponent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.MenuContribution;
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

/** Chat UI: the chat shell — opens, starts, renames, files, deletes and branches off the caller's own chats. */
@UiEndpoint(name = "ChatSession", value = ChatSessionUiService.API, routes = "ai.mindconnect.agent.chat.ui.route")
public class ChatSessionUiService {

    public static final String API = "/chat";

    private static final Logger log = LoggerFactory.getLogger(ChatSessionUiService.class);

    private final SessionOwnership ownership;
    private final ChatShellPage shellPage;
    private final ChatSessionLifecycle lifecycle;
    private final ChatAgentCopyEditor agentCopyEditor;
    private final SessionManagement sessionManagement;

    public ChatSessionUiService(SessionOwnership ownership, ChatShellPage shellPage, ChatSessionLifecycle lifecycle,
                                ChatAgentCopyEditor agentCopyEditor, SessionManagement sessionManagement) {
        this.ownership = ownership;
        this.shellPage = shellPage;
        this.lifecycle = lifecycle;
        this.agentCopyEditor = agentCopyEditor;
        this.sessionManagement = sessionManagement;
    }

    /** The chats this service opens, as the entries a host's menu lists on every page. */
    public MenuContribution menuContribution() {
        return new ChatMenuContribution(sessionManagement, lifecycle, shellPage);
    }

    @UiGet
    public UiPage home(@UiValue UserId user, UiSession uiSession) {
        var sessions = lifecycle.chats(user);
        var latest = ChatLanding.pick(sessions, ChatVisitTracker.last(uiSession), lifecycle::written)
                .flatMap(id -> ownership.findForWriting(id, user));
        return latest.isEmpty() ? shellPage.emptyPage() : shell(latest.get(), sessions, uiSession);
    }

    @UiPost("/sessions")
    public UiPage createSession(@UiValue UserId user, UiSession uiSession) {
        return shell(lifecycle.create(user), lifecycle.chats(user), uiSession);
    }

    @UiGet("/sessions/{sessionId}")
    public UiResponse getSession(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return getSession(sessionId, user, ChatShellComponent.History.CHAT, uiSession);
    }

    public UiResponse getSession(String sessionId, UserId user, ChatShellComponent.History history,
                                 UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user,
                session -> shell(session, lifecycle.historyOf(user, session), history, uiSession));
    }

    @UiPost("/agents/{agentId}/sessions")
    public UiResponse startSession(String agentId, @UiValue UserId user, UiSession uiSession) {
        return startSession(AgentId.of(agentId), user, ManagedSession.CHAT, ChatShellComponent.History.CHAT, uiSession);
    }

    public UiResponse startSession(AgentId agentId, UserId user, String sessionType,
                                   ChatShellComponent.History history, UiSession uiSession) {
        return UiResponse.page(lifecycle.start(agentId, user, sessionType)
                .map(session -> shell(session, lifecycle.historyOf(user, session), history, uiSession)));
    }

    @UiGet("/sessions/{sessionId}/rename")
    public UiResponse renameDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> DialogPatch.open(ChatShellComponent.DIALOG_ID,
                ChatRenameComponent.TITLE, ChatRenameComponent.form(session.id(), session.title().orElse(null))));
    }

    @UiPost("/sessions/{sessionId}/rename")
    public UiResponse rename(String sessionId, Map<String, Object> raw, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user, session -> shell(
                lifecycle.rename(session.id(), new FormBody(raw).str("title")), lifecycle.chats(user), uiSession));
    }

    @UiGet("/sessions/{sessionId}/section")
    public UiResponse sectionDialog(String sessionId, @UiValue UserId user) {
        return OwnedChat.patch(ownership, sessionId, user, session -> DialogPatch.open(ChatShellComponent.DIALOG_ID,
                ChatSectionComponent.TITLE,
                ChatSectionComponent.form(session, ChatSection.names(lifecycle.chats(user)))));
    }

    @UiPost("/sessions/{sessionId}/section")
    public UiResponse moveToSection(String sessionId, Map<String, Object> raw, @UiValue UserId user,
                                    UiSession uiSession) {
        FormBody form = new FormBody(raw);
        String named = form.str(ChatSectionComponent.NEW_SECTION);
        String section = named == null || named.isBlank() ? form.str(ChatSectionComponent.SECTION) : named;
        return OwnedChat.page(ownership, sessionId, user, session -> shell(
                lifecycle.moveToSection(session.id(), section), lifecycle.chats(user), uiSession));
    }

    @UiGet("/sections/{sectionId}/rename")
    public UiResponse renameSectionDialog(String sectionId, @UiValue UserId user) {
        return ChatSection.withId(lifecycle.chats(user), sectionId)
                .map(section -> UiResponse.patch(DialogPatch.open(ChatShellComponent.DIALOG_ID,
                        ChatSectionRenameComponent.TITLE, ChatSectionRenameComponent.form(section))))
                .orElseGet(UiResponse::notFound);
    }

    @UiPost("/sections/{sectionId}/rename")
    public UiResponse renameSection(String sectionId, Map<String, Object> raw, @UiValue UserId user,
                                    UiSession uiSession) {
        return ChatSection.withId(lifecycle.chats(user), sectionId)
                .map(section -> {
                    lifecycle.renameSection(user, section, new FormBody(raw).str(ChatSectionRenameComponent.NAME));
                    return UiResponse.page(home(user, uiSession));
                })
                .orElseGet(UiResponse::notFound);
    }

    @UiPost("/sessions/{sessionId}/delete")
    public UiResponse deleteSession(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user, session -> shell(
                lifecycle.deleteToNewest(session.id(), user), lifecycle.chats(user), uiSession));
    }

    @UiPost("/sessions/{sessionId}/fork-on-current-agent")
    public UiResponse forkOnCurrentAgent(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.answer(ownership, sessionId, user, session -> UiResponse.page(
                agentCopyEditor.forkOnCurrentAgent(session)
                        .map(forked -> shell(forked, lifecycle.historyOf(user, forked), uiSession))));
    }

    @UiPost("/sessions/{sessionId}/fork-as-child")
    public UiResponse forkAsChild(String sessionId, @UiValue UserId user, UiSession uiSession) {
        return OwnedChat.page(ownership, sessionId, user, parent -> {
            ManagedSession child = sessionManagement.forkAsChild(parent.id());
            log.info("Chat {} branched off into {}", sessionId, child.id().value());
            return shell(child, lifecycle.historyOf(user, child), uiSession);
        });
    }

    UiPage shell(ManagedSession session, List<ManagedSession> sessions, UiSession uiSession) {
        return shell(session, sessions, ChatShellComponent.History.CHAT, uiSession);
    }

    private UiPage shell(ManagedSession session, List<ManagedSession> sessions, ChatShellComponent.History history,
                         UiSession uiSession) {
        ChatVisitTracker.remember(uiSession, session.id());
        return shellPage.page(ChatMark.shown(sessionManagement, session), sessions, history);
    }
}
