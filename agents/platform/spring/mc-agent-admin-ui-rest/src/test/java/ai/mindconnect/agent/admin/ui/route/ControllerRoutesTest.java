package ai.mindconnect.agent.admin.ui.route;

import ai.mindconnect.agent.admin.ui.rest.SessionUiController;
import ai.mindconnect.agent.chat.ui.rest.ChatUiController;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static ai.mindconnect.ui.mvc.UiActions.ROW_ID;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * The hand-written routes the screens call give the verb and the URL that a trigger derived from the controller
 * method gives, for a plain id, one that needs encoding, and the table row's id. The endpoints' routes are
 * generated with their bindings: {@link GeneratedRoutesTest}.
 */
class ControllerRoutesTest {

    private static final String ROW = ROW_ID.toString();

    @ParameterizedTest
    @ValueSource(strings = {"s1", "a b/c?d&é"})
    void sessions(String id) {
        assertThat(SessionRoutes.trace(id, RoutePath.ROW_ID))
                .isEqualTo(trigger(on(SessionUiController.class).getTrace(id, ROW)));
        assertThat(SessionRoutes.searchTraces(id, "f"))
                .isEqualTo(trigger(on(SessionUiController.class).searchTraces(id, null), "f"));
        assertThat(ChatRoutes.startSession(id)).isEqualTo(trigger(on(ChatUiController.class).startSession(id, null)));
        assertThat(ChatRoutes.session(RoutePath.ROW_ID)).isEqualTo(trigger(on(ChatUiController.class).getSession(ROW, null)));
        assertThat(ChatRoutes.session(id)).isEqualTo(trigger(on(ChatUiController.class).getSession(id, null)));
    }
}
