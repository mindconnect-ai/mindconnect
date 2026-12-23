package ai.mindconnect.agent.admin.ui.shell;

import ai.mindconnect.ui.endpoint.UiSession;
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
 * the host's own entries on every page but those under Settings.
 */
class AdminLayoutChatNavTest {

    private static final ChatNavigation TWO_CHATS = new ChatNavigation() {
        @Override
        public Optional<UiMenuItem> newChat() {
            return Optional.of(UiMenuItem.of("chat-new", "New chat"));
        }

        @Override
        public List<UiMenuItem> rows(String navigate, UiSession uiSession) {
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

    private static UiMenuItem chat(List<UiMenuItem> menu) {
        return menu.stream().filter(item -> "nav-chat".equals(item.getId())).findFirst().orElseThrow();
    }

    @Test
    void chat_folds_the_new_chat_and_the_chats_under_it_above_settings() {
        List<UiMenuItem> menu = menu(layout().chats(TWO_CHATS, UiSession.inMemory()), "/admin/profile");

        assertThat(menu).extracting(UiMenuItem::getId).containsExactly("nav-chat", "nav-settings");
        assertThat(chat(menu).getChildren()).extracting(UiMenuItem::getId)
                .containsExactly("chat-new", "chat-s1", "chat-s2");
        assertThat(chat(menu).isOpen()).isTrue();
    }

    @Test
    void chat_arrives_shut_on_a_page_another_entry_of_the_menu_leads_to() {
        AdminLayout layout = layout().chats(TWO_CHATS, UiSession.inMemory())
                .contributions(List.of(AdminMenuContribution.Entry.group("nav-office", "Office", "mail",
                        List.of(AdminMenuContribution.Entry.of("nav-mail", "Mail", "/office/mail", "mail")))));

        assertThat(menu(layout, "/office/mail")).extracting(UiMenuItem::getId)
                .containsExactly("nav-chat", "nav-office", "nav-settings");
        assertThat(chat(menu(layout, "/office/mail")).isOpen()).isFalse();
        assertThat(chat(menu(layout, "/chat/sessions/s1")).isOpen()).isTrue();
    }

    @Test
    void a_page_under_settings_lists_the_settings_and_the_way_back_without_the_chats() {
        assertThat(menu(layout().chats(TWO_CHATS, UiSession.inMemory()), "/admin/agents")).extracting(UiMenuItem::getId)
                .containsExactly("nav-back", "nav-group-ai", "nav-group-tools", "nav-group-data", "nav-install",
                        "nav-api", "nav-version");
    }

    @Test
    void a_user_of_the_namespace_gets_the_chats_as_well() {
        assertThat(chat(menu(layout().chatOnly(true).chats(TWO_CHATS, UiSession.inMemory()), "/chat/sessions/s1")).getChildren())
                .extracting(UiMenuItem::getId, UiMenuItem::isSelected)
                .contains(tuple("chat-s1", true),
                        tuple("chat-s2", false));
    }

    @Test
    void a_host_without_a_chat_keeps_its_menu() {
        assertThat(menu(layout(), "/admin/profile")).extracting(UiMenuItem::getId)
                .containsExactly("nav-chat", "nav-settings");
    }
}
