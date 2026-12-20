package ai.mindconnect.agent.admin.ui.rest.web;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.ui.shell.ChatNavigation;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.ChatHistorySource;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/**
 * Admin UI web layer: the chats of the caller for the side navigation, read with the scope's user and the
 * servlet session of the request being answered. The source is asked for late: the chat that provides it is
 * built after the admin UI, with the admin's own chat host.
 */
public final class ServletChatNavigation implements ChatNavigation {

    private final Supplier<Optional<ChatHistorySource>> chatHistorySource;
    private final ScopeSupplier scope;

    public ServletChatNavigation(Supplier<Optional<ChatHistorySource>> chatHistorySource, ScopeSupplier scope) {
        this.chatHistorySource = chatHistorySource;
        this.scope = scope;
    }

    @Override
    public Optional<UiMenuItem> newChat() {
        return chatHistorySource.get().map(ChatHistorySource::newChat);
    }

    @Override
    public List<UiMenuItem> rows(String navigate) {
        Optional<UserId> caller = scope.get().userIfAny();
        if (caller.isEmpty() || !(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet)) {
            return List.of();
        }
        return chatHistorySource.get()
                .map(source -> source.rows(caller.get(), navigate, new ServletUiSession(servlet.getRequest())))
                .orElse(List.of());
    }

    /** The servlet session under the names the endpoint framework stores a UI session's values by. */
    private record ServletUiSession(HttpServletRequest request) implements UiSession {

        @Override
        public <T> T get(String key, Supplier<T> initial) {
            T known = get(key);
            if (known != null) return known;
            T created = initial.get();
            put(key, created);
            return created;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(String key) {
            HttpSession session = request.getSession(false);
            return session == null ? null : (T) session.getAttribute(key);
        }

        @Override
        public void remove(String key) {
            HttpSession session = request.getSession(false);
            if (session != null) session.removeAttribute(key);
        }

        @Override
        public void put(String key, Object value) {
            request.getSession(true).setAttribute(key, value);
        }
    }
}
