package ai.mindconnect.agent.chat.ui.session;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chat UI: what the chat keeps at a session under metadata keys of its own. When the chat first had the session on
 * screen: one without that is new, wherever it was started. And that a branch of the session's tree was on screen:
 * the menu lists the branches of such a session under it, on every page.
 */
public final class ChatMark {

    private static final Logger log = LoggerFactory.getLogger(ChatMark.class);

    public static final String SHOWN_AT = "chat.shownAt";

    public static final String BRANCHED = "chat.branched";

    private ChatMark() {
    }

    static boolean isNew(ManagedSession session) {
        return !session.metadata().containsKey(SHOWN_AT);
    }

    static boolean isBranched(ManagedSession session) {
        return Boolean.TRUE.equals(session.metadata().get(BRANCHED));
    }

    static Set<SessionId> newAmong(List<ManagedSession> sessions, ManagedSession shown) {
        return sessions.stream()
                .filter(ChatMark::isNew)
                .map(ManagedSession::id)
                .filter(id -> shown == null || !id.equals(shown.id()))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** The session as it is once the chat has it on screen; a mark that cannot be kept costs the page nothing. */
    static ManagedSession shown(SessionManagement sessionManagement, ManagedSession session) {
        try {
            ManagedSession marked = isNew(session)
                    ? sessionManagement.setMetadata(session.id(), SHOWN_AT, Instant.now().toString()) : session;
            if (ChatForkTree.isBranch(session)) {
                ManagedSession root = ChatForkTree.root(sessionManagement, session);
                if (!isBranched(root)) {
                    sessionManagement.setMetadata(root.id(), BRANCHED, true);
                }
            }
            return marked;
        } catch (RuntimeException e) {
            log.warn("Chat {} was shown but not marked: {}", session.id().value(), e.toString());
            return session;
        }
    }
}
