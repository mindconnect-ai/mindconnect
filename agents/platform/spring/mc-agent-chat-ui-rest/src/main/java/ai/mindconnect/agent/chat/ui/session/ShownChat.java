package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.ui.endpoint.UiSession;

import java.time.Instant;

/** Chat UI: the chat this browser last had on screen and the chats it has seen, kept in the user's UI session. */
final class ShownChat {

    static final String LAST_SHOWN_CHAT = "mc.chat.lastShown";
    static final String SEEN_CHATS = "mc.chat.seen";

    private ShownChat() {
    }

    static SessionId last(UiSession session) {
        Object value = session.get(LAST_SHOWN_CHAT, () -> null);
        return value instanceof String id ? SessionId.of(id) : null;
    }

    static SeenChats remember(UiSession session, SessionId sessionId) {
        Object stored = session.get(SEEN_CHATS, () -> null);
        SeenChats seen = (stored instanceof SeenChats known ? known : SeenChats.from(Instant.now())).withShown(sessionId);
        replace(session, LAST_SHOWN_CHAT, sessionId.value());
        replace(session, SEEN_CHATS, seen);
        return seen;
    }

    private static void replace(UiSession session, String key, Object value) {
        session.remove(key);
        session.get(key, () -> value);
    }
}
