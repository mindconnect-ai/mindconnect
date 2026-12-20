package ai.mindconnect.agent.chat.ui.component;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiText;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** A host that lists the chats in its own navigation gets the rows, and the chat keeps no drawer beside them. */
class ChatShellComponentHostedHistoryTest {

    private static final ChatHost LISTING_HOST = new ChatHost() {
        @Override
        public boolean showsChatHistory() {
            return true;
        }
    };

    private static ManagedSession session(String id, String type) {
        return new ManagedSession(SessionId.of(id), UserId.of("ada"), Optional.empty(), Optional.empty(),
                Optional.of("a talk"), type, SessionStatus.IDLE, SessionDirectories.NONE, Instant.now(), Map.of());
    }

    private final ManagedSession chat = session("s1", ManagedSession.CHAT);

    private ChatShellComponent shell() {
        return new ChatShellComponent(List.of(chat), chat, "Chat", UiText.of("c", "x"));
    }

    @Test
    void a_chat_in_a_listing_host_renders_no_drawer() {
        assertThat(shell().withHostedHistory(true).render().getMenu()).isNull();
        assertThat(shell().render().getMenu()).isNotNull();
    }

    @Test
    void the_rows_handed_to_the_host_are_the_drawers_rows() {
        assertThat(shell().rows()).extracting(UiMenuItem::getId, UiMenuItem::getHref, UiMenuItem::isSelected)
                .containsExactly(tuple("chat-s1", "/chat/sessions/s1", true));
        assertThat(shell().newChat().getId()).isEqualTo("chat-new");
    }

    @Test
    void only_a_persons_chat_has_its_history_in_the_host() {
        assertThat(ChatShellComponent.historyInHost(LISTING_HOST, chat)).isTrue();
        assertThat(ChatShellComponent.historyInHost(LISTING_HOST, session("s2", "office")))
                .as("a feature's sessions are not among the host's chats, so they keep their drawer").isFalse();
        assertThat(ChatShellComponent.historyInHost(ChatHost.NONE, chat)).isFalse();
    }
}
