package ai.mindconnect.agent.chat.ui.route;

import ai.mindconnect.agent.ui.shared.ChatRoutes;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The chat routes other UIs open a chat with are the chat's own. */
class ChatRoutesTest {

    @Test
    void the_shared_routes_are_the_chats() {
        assertThat(ChatRoutes.START_SESSION.method()).isEqualTo(ChatSessionRoutes.START_SESSION.method());
        assertThat(ChatRoutes.START_SESSION.path()).isEqualTo(ChatSessionRoutes.START_SESSION.path());
        assertThat(ChatRoutes.GET_SESSION.method()).isEqualTo(ChatSessionRoutes.GET_SESSION.method());
        assertThat(ChatRoutes.GET_SESSION.path()).isEqualTo(ChatSessionRoutes.GET_SESSION.path());
    }
}
