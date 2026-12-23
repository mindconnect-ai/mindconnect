package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.ui.shared.ChatHistorySource;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Admin shell: the chats of the scope's user from the chat's own history source. The source is asked for on every
 * page: the chat that provides it is built after the admin UI, with the admin's own chat host.
 */
public final class ChatHistoryNavigation implements ChatNavigation {

    private final Supplier<Optional<ChatHistorySource>> chatHistorySource;
    private final ScopeSupplier scope;

    public ChatHistoryNavigation(Supplier<Optional<ChatHistorySource>> chatHistorySource, ScopeSupplier scope) {
        this.chatHistorySource = chatHistorySource;
        this.scope = scope;
    }

    @Override
    public Optional<UiMenuItem> newChat() {
        return chatHistorySource.get().map(ChatHistorySource::newChat);
    }

    @Override
    public List<UiMenuItem> rows(String navigate, UiSession uiSession) {
        Optional<UserId> caller = scope.get().userIfAny();
        if (caller.isEmpty()) {
            return List.of();
        }
        return chatHistorySource.get().map(source -> source.rows(caller.get(), navigate, uiSession)).orElse(List.of());
    }
}
