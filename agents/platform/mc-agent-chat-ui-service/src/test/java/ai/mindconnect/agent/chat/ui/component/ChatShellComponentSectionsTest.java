package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.ui.model.UiField;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiText;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** A chat filed under a section stands in that section's group; the groups lead the history, the other chats follow. */
class ChatShellComponentSectionsTest {

    private static ManagedSession chat(String id, String section) {
        Map<String, Object> metadata = section == null ? Map.of() : Map.of(ChatSection.KEY, section);
        return new ManagedSession(SessionId.of(id), UserId.of("ada"), Optional.empty(), Optional.empty(),
                Optional.of("talk " + id), ManagedSession.CHAT, SessionStatus.IDLE, SessionDirectories.NONE,
                Instant.now(), metadata);
    }

    private static List<UiMenuItem> rows(ManagedSession... chats) {
        return new ChatShellComponent(List.of(chats), chats[0], "Chat", UiText.of("c", "x")).rows();
    }

    @Test
    void sections_lead_in_alphabetical_order_and_the_unfiled_chats_follow() {
        List<UiMenuItem> rows = rows(chat("s1", null), chat("s2", "Work"), chat("s3", "Home"), chat("s4", "Work"));

        assertThat(rows).extracting(UiMenuItem::getLabel).containsExactly("Home", "Work", "talk s1");
        assertThat(rows.get(1).getChildren()).extracting(UiMenuItem::getId).containsExactly("chat-s2", "chat-s4");
    }

    @Test
    void a_section_arrives_open_and_under_an_id_no_chat_row_has() {
        UiMenuItem section = rows(chat("s1", "Work")).get(0);

        assertThat(section.isOpen()).isTrue();
        assertThat(section.getId()).as("the page tells chat rows by this prefix").doesNotStartWith("chat-");
    }

    @Test
    void a_name_is_one_section_however_it_is_cased_and_a_blank_one_is_none() {
        List<UiMenuItem> rows = rows(chat("s1", "Work"), chat("s2", "work "), chat("s3", " "));

        assertThat(rows).extracting(UiMenuItem::getLabel).containsExactly("Work", "talk s3");
        assertThat(rows.get(0).getChildren()).hasSize(2);
    }

    @Test
    void the_form_offers_the_sections_that_exist_with_the_chats_own_picked() {
        ManagedSession filed = chat("s1", "Work");

        var form = ChatSectionComponent.form(filed, ChatSection.names(List.of(filed, chat("s2", "Home"))));

        UiField pick = form.getFields().get(0);
        assertThat(pick.getOptions()).extracting(UiField.Option::getValue).containsExactly("", "Home", "Work");
        assertThat(pick.getValue()).isEqualTo("Work");
    }
}
