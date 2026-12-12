package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.ui.endpoint.UiSession;

import java.time.Instant;

/** Chat UI: the chat this browser last had on screen and the chats it has seen, kept in the user's UI session. */
final class ChatVisitTracker {

    static final String LAST_SHOWN_CHAT = "mc.chat.lastShown";
    static final String SEEN_CHATS = "mc.chat.seen";

    private ChatVisitTracker() {
    }

    static SessionId last(UiSession session) {
        Object value = session.get(LAST_SHOWN_CHAT);
        return value instanceof String id ? SessionId.of(id) : null;
    }

    static SeenChats remember(UiSession session, SessionId sessionId) {
        Object stored = session.get(SEEN_CHATS);
        SeenChats seen = (stored instanceof SeenChats known ? known : SeenChats.from(Instant.now())).withShown(sessionId);
        session.put(LAST_SHOWN_CHAT, sessionId.value());
        session.put(SEEN_CHATS, seen);
        return seen;
    }
}
