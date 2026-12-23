package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;

import java.util.List;
import java.util.Optional;

/**
 * Admin shell: the chats of the user being answered as the side navigation lists them, on every page, with the UI
 * session of the request the page answers; {@link #NONE} for a host without a chat.
 */
public interface ChatNavigation {

    ChatNavigation NONE = new ChatNavigation() {
        @Override
        public Optional<UiMenuItem> newChat() {
            return Optional.empty();
        }

        @Override
        public List<UiMenuItem> rows(String navigate, UiSession uiSession) {
            return List.of();
        }
    };

    Optional<UiMenuItem> newChat();

    List<UiMenuItem> rows(String navigate, UiSession uiSession);
}
