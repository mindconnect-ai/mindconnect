package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.ui.shared.ChatHistorySource;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiMenuItem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The navigation asks the chat's source for the chats of the scope's user with the UI session it is handed, and
 * lists nothing where no user is answered or the host has no chat.
 */
class ChatHistoryNavigationTest {

    private static final UserId ALICE = UserId.of("alice");

    private static final ChatHistorySource NAMING_USER_PAGE_AND_SESSION = new ChatHistorySource() {
        @Override
        public UiMenuItem newChat() {
            return UiMenuItem.of("chat-new", "New chat");
        }

        @Override
        public List<UiMenuItem> rows(UserId user, String navigate, UiSession uiSession) {
            return List.of(UiMenuItem.of("row", user.value() + " on " + navigate + " seen " + uiSession.get("seen")));
        }
    };

    @Test
    void the_rows_are_the_sources_for_the_scopes_user_the_page_and_the_session_handed_in() {
        UiSession uiSession = UiSession.inMemory();
        uiSession.put("seen", "two chats");
        var navigation = new ChatHistoryNavigation(() -> Optional.of(NAMING_USER_PAGE_AND_SESSION),
                () -> Scope.of(Namespace.DEFAULT, ALICE));

        assertThat(navigation.rows("/admin/profile", uiSession)).extracting(UiMenuItem::getLabel)
                .containsExactly("alice on /admin/profile seen two chats");
        assertThat(navigation.newChat()).map(UiMenuItem::getId).contains("chat-new");
    }

    @Test
    void nothing_is_listed_where_nobody_is_answered_or_the_host_has_no_chat() {
        var withoutUser = new ChatHistoryNavigation(() -> Optional.of(NAMING_USER_PAGE_AND_SESSION),
                () -> Scope.of(Namespace.DEFAULT));
        var withoutChat = new ChatHistoryNavigation(Optional::empty, () -> Scope.of(Namespace.DEFAULT, ALICE));

        assertThat(withoutUser.rows("/admin/profile", UiSession.inMemory())).isEmpty();
        assertThat(withoutChat.rows("/admin/profile", UiSession.inMemory())).isEmpty();
        assertThat(withoutChat.newChat()).isEmpty();
    }
}
