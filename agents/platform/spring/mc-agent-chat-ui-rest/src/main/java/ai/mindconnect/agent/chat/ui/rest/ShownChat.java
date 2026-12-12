package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.Instant;

/** Chat UI on Spring: the chat this browser last had on screen and the chats it has seen, kept in the HTTP session. */
final class ShownChat {

    static final String LAST_SHOWN_CHAT = "mc.chat.lastShown";
    static final String SEEN_CHATS = "mc.chat.seen";

    private ShownChat() {
    }

    static SessionId last() {
        var attributes = RequestContextHolder.getRequestAttributes();
        Object value = attributes == null ? null
                : attributes.getAttribute(LAST_SHOWN_CHAT, RequestAttributes.SCOPE_SESSION);
        return value instanceof String id ? SessionId.of(id) : null;
    }

    static SeenChats remember(SessionId sessionId) {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) return SeenChats.from(Instant.now()).withShown(sessionId);
        int session = RequestAttributes.SCOPE_SESSION;
        attributes.setAttribute(LAST_SHOWN_CHAT, sessionId.value(), session);
        Object stored = attributes.getAttribute(SEEN_CHATS, session);
        SeenChats seen = (stored instanceof SeenChats known ? known : SeenChats.from(Instant.now())).withShown(sessionId);
        attributes.setAttribute(SEEN_CHATS, seen, session);
        return seen;
    }
}
