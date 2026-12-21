package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.ChatHistorySource;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;

import java.util.List;
import java.util.Optional;

/** Chat UI: the chats of the management runtime as a host's side navigation shows them, row for row as the chat's own history. */
public final class ManagedChatHistorySource implements ChatHistorySource {

    private static final String CHAT_PAGE = "/chat/sessions/";

    private final SessionManagement sessionManagement;
    private final ChatSessionLifecycle lifecycle;
    private final ChatShellPage shellPage;

    public ManagedChatHistorySource(SessionManagement sessionManagement, ChatSessionLifecycle lifecycle,
                                    ChatShellPage shellPage) {
        this.sessionManagement = sessionManagement;
        this.lifecycle = lifecycle;
        this.shellPage = shellPage;
    }

    @Override
    public UiMenuItem newChat() {
        return shellPage.newChat();
    }

    @Override
    public List<UiMenuItem> rows(UserId user, String navigate, UiSession uiSession) {
        return shellPage.rows(shownChat(navigate).orElse(null), lifecycle.chats(user),
                ChatVisitTracker.seen(uiSession));
    }

    private Optional<ManagedSession> shownChat(String navigate) {
        if (navigate == null || !navigate.startsWith(CHAT_PAGE)) return Optional.empty();
        String id = navigate.substring(CHAT_PAGE.length()).split("[/?#]", 2)[0];
        return sessionManagement.findSession(SessionId.of(id))
                .filter(session -> ManagedSession.CHAT.equals(session.type()));
    }
}
