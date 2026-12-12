package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.ui.endpoint.UiRoute;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The hand-written routes the screens call give the verb and the URL that the chat's generated routes give, for a
 * plain id, one that needs encoding, and the table row's id. The endpoints' routes are generated with their
 * bindings: {@link GeneratedRoutesTest}.
 */
class ControllerRoutesTest {

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void chat(String id) {
        assertThat(ChatRoutes.START_SESSION).isEqualTo(ChatSessionRoutes.START_SESSION);
        assertThat(ChatRoutes.SESSION).isEqualTo(ChatSessionRoutes.GET_SESSION);
        assertThat(ChatRoutes.startSession(id)).isEqualTo(ChatSessionRoutes.startSession(id));
        assertThat(ChatRoutes.session(UiRoute.ROW_ID)).isEqualTo(ChatSessionRoutes.getSessionRow());
        assertThat(ChatRoutes.session(id)).isEqualTo(ChatSessionRoutes.getSession(id));
    }
}
