package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.model.UiAppShell;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiPage;
import ai.mindconnect.ui.model.UiStack;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * The chats are part of the one side navigation: starting a chat is its first entry, and the user's chats follow
 * the host's own entries on every page, not only on the chat's.
 */
class AdminLayoutChatNavTest {

    private static final ChatNavigation TWO_CHATS = new ChatNavigation() {
        @Override
        public Optional<UiMenuItem> newChat() {
            return Optional.of(UiMenuItem.of("chat-new", "New chat"));
        }

        @Override
        public List<UiMenuItem> rows(String navigate) {
            return List.of(UiMenuItem.link("chat-s1", "a talk", "/chat/sessions/s1")
                            .selected("/chat/sessions/s1".equals(navigate)),
                    UiMenuItem.link("chat-s2", "another talk", "/chat/sessions/s2"));
        }
    };

    private static List<UiMenuItem> menu(AdminLayout layout, String navigate) {
        UiPage page = layout.withLayout(UiPage.of(navigate, UiStack.of("body")));
        return ((UiAppShell) page.getNode()).getMenu().getItems();
    }

    private static AdminLayout layout() {
        return new AdminLayout("alice", true, "0.8.3", null, null, false, false);
    }

    @Test
    void new_chat_leads_the_menu_and_the_chats_close_it_before_the_version() {
        assertThat(menu(layout().chats(TWO_CHATS), "/admin/agents")).extracting(UiMenuItem::getId)
                .containsExactly("chat-new", "nav-chat", "nav-group-ai", "nav-group-tools", "nav-group-data",
                        "nav-install", "nav-api", "chat-s1", "chat-s2", "nav-version");
    }

    @Test
    void a_user_of_the_namespace_gets_the_chats_as_well() {
        assertThat(menu(layout().chatOnly(true).chats(TWO_CHATS), "/chat/sessions/s1"))
                .extracting(UiMenuItem::getId, UiMenuItem::isSelected)
                .contains(tuple("chat-s1", true),
                        tuple("chat-s2", false));
    }

    @Test
    void a_host_without_a_chat_keeps_its_menu() {
        assertThat(menu(layout(), "/admin/agents")).extracting(UiMenuItem::getId)
                .doesNotContain("chat-new").first().isEqualTo("nav-chat");
    }
}
