package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ui.component.ChatSection;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Chat UI: the user's chats, listed, opened, renamed and deleted on the way to the shell page. */
public final class ChatSessionLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ChatSessionLifecycle.class);

    private final SessionManagement sessionManagement;
    private final DefaultChat defaultChat;

    public ChatSessionLifecycle(SessionManagement sessionManagement, DefaultChat defaultChat) {
        this.sessionManagement = sessionManagement;
        this.defaultChat = defaultChat;
    }

    public List<ManagedSession> chats(UserId user) {
        return sessionManagement.getSessions(user).stream()
                .filter(session -> ManagedSession.CHAT.equals(session.type()))
                .toList();
    }

    public List<ManagedSession> historyOf(UserId user, ManagedSession session) {
        if (ManagedSession.CHAT.equals(session.type())) {
            return chats(user);
        }
        String agentId = session.agentId().map(AgentId::value).orElse(null);
        return sessionManagement.getSessions(user).stream()
                .filter(listed -> session.type().equals(listed.type())
                        && Objects.equals(listed.agentId().map(AgentId::value).orElse(null), agentId))
                .toList();
    }

    public boolean written(ManagedSession chat) {
        try {
            return !sessionManagement.getMessages(chat.id()).isEmpty();
        } catch (RuntimeException e) {
            log.debug("Could not tell whether chat {} is empty: {}", chat.id(), e.toString());
            return true;
        }
    }

    public ManagedSession create(UserId user) {
        var session = defaultChat.open(user);
        log.info("New chat {}", session.id());
        return session;
    }

    public ManagedSession forkAsChild(SessionId parent) {
        ManagedSession child = sessionManagement.forkAsChild(parent);
        log.info("Chat {} branched off into {}", parent.value(), child.id().value());
        return child;
    }

    public Optional<ManagedSession> start(AgentId agentId, UserId user, String type) {
        return defaultChat.open(agentId, user, type);
    }

    public ManagedSession rename(SessionId sessionId, String title) {
        if (title != null && !title.isBlank()) {
            sessionManagement.rename(sessionId, title.trim());
        }
        return sessionManagement.getSession(sessionId);
    }

    /** Files the chat under {@code section}; a blank name takes it back among the recent chats. */
    public ManagedSession moveToSection(SessionId sessionId, String section) {
        return sessionManagement.setMetadata(sessionId, ChatSection.KEY, section == null ? "" : section.trim());
    }

    /** Gives the section another name: every chat of the user's that stands in it moves along. */
    public void renameSection(UserId user, String section, String name) {
        if (name == null || name.isBlank()) return;
        chats(user).stream().filter(chat -> ChatSection.holds(section, chat))
                .forEach(chat -> moveToSection(chat.id(), name));
    }

    public ManagedSession deleteToNewest(SessionId sessionId, UserId user) {
        sessionManagement.delete(sessionId);
        log.info("Chat {} deleted", sessionId);
        var sessions = chats(user);
        return sessions.isEmpty() ? defaultChat.open(user) : sessions.get(0);
    }
}
