package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.ui.endpoint.UiSession;


/** Chat UI: the chat this browser last had on screen, kept in the user's UI session; the chat's start page opens it again. */
final class ChatVisitTracker {

    static final String LAST_SHOWN_CHAT = "mc.chat.lastShown";

    private ChatVisitTracker() {
    }

    static SessionId last(UiSession session) {
        Object value = session.get(LAST_SHOWN_CHAT);
        return value instanceof String id ? SessionId.of(id) : null;
    }

    static void remember(UiSession session, SessionId sessionId) {
        session.put(LAST_SHOWN_CHAT, sessionId.value());
    }
}
