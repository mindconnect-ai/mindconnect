package ai.mindconnect.adminui.ui.route;

import ai.mindconnect.adminui.ui.controller.AgentUiController;
import ai.mindconnect.adminui.ui.page.NamespacesPage;
import org.junit.jupiter.api.Test;

import static ai.mindconnect.ui.mvc.UiActions.ROW_ID;
import static ai.mindconnect.ui.mvc.UiActions.trigger;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.servlet.mvc.method.annotation.MvcUriComponentsBuilder.on;

/**
 * The routes give the verb and the URL that a trigger derived from the controller method gives, ids that need
 * encoding and the table row's id included.
 */
class AgentRoutesTest {

    private static final String ID = "a1";
    /** Blanks, a slash, a question mark and an umlaut: what an id is not, but the encoding must agree on. */
    private static final String ODD = "a b/c?d&é";

    @Test
    void eachRouteIsWhatTheControllerMethodDerives() {
        for (String id : new String[]{ID, ODD}) {
            assertThat(AgentRoutes.detail(id)).isEqualTo(trigger(on(AgentUiController.class).detail(id, null, null, null)));
            assertThat(AgentRoutes.editForm(id)).isEqualTo(trigger(on(AgentUiController.class).editForm(id)));
            assertThat(AgentRoutes.update(id, "form")).isEqualTo(trigger(on(AgentUiController.class).update(id, null, null), "form"));
            assertThat(AgentRoutes.copy(id)).isEqualTo(trigger(on(AgentUiController.class).copy(id)));
            assertThat(AgentRoutes.delete(id)).isEqualTo(trigger(on(AgentUiController.class).delete(id)));
            assertThat(AgentRoutes.deleteSession(id, ODD))
                    .isEqualTo(trigger(on(AgentUiController.class).deleteSession(id, ODD, null)));
        }
        assertThat(AgentRoutes.list()).isEqualTo(trigger(on(AgentUiController.class).list(null)));
        assertThat(AgentRoutes.search("form")).isEqualTo(trigger(on(AgentUiController.class).search(null), "form"));
        assertThat(AgentRoutes.newForm()).isEqualTo(trigger(on(AgentUiController.class).newForm()));
        assertThat(AgentRoutes.create("form")).isEqualTo(trigger(on(AgentUiController.class).create(null, null), "form"));
    }

    @Test
    void theRowIdStaysAPlaceholder() {
        assertThat(AgentRoutes.deleteSession(ID, RoutePath.ROW_ID))
                .isEqualTo(trigger(on(AgentUiController.class).deleteSession(ID, ROW_ID.toString(), null)));
        assertThat(AgentRoutes.deleteSession(ID, RoutePath.ROW_ID).getUrl()).endsWith("/sessions/{id}");
    }

    @Test
    void theGroupsLieBelowTheNamespaces() {
        assertThat(NamespaceGroupRoutes.API).isEqualTo(NamespacesPage.API + "/{id}/groups");
        assertThat(NamespaceGroupRoutes.groups("acme")).isEqualTo(NamespacesPage.API + "/acme/groups");
    }
}
