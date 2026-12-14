package ai.mindconnect.agent.admin;

import ai.mindconnect.agent.admin.ui.rest.web.WorkflowAdminLayoutAdvice;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.rest.AdminUiEndpointConfig;
import ai.mindconnect.agent.registry.admin.ui.RegistrySourceUiService;
import ai.mindconnect.mcp.gateway.admin.ui.McpServerUiService;
import ai.mindconnect.workflow.admin.ui.WorkflowAdminUiController;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.method.HandlerTypePredicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The admin shell — header, nav, user widget — is laid around a screen's page
 * by {@link WorkflowAdminLayoutAdvice} for a controller and by the layout filter of
 * {@link AdminUiEndpointConfig} for an endpoint, and both pick their screens by
 * package name, as strings. It has to: admin-ui-rest must not depend on the modules
 * it wraps. So the compiler cannot notice when one of those packages moves,
 * the build stays green, and the moved screen renders without header or nav.
 *
 * <p>This is the place both halves meet, so this is where it is checked — with
 * Spring's own matcher, not a copy of its rule.
 */
class AdminLayoutReachesEveryScreenTest {

    private static final HandlerTypePredicate WRAPPED = HandlerTypePredicate.forBasePackage(
            WorkflowAdminLayoutAdvice.class.getAnnotation(ControllerAdvice.class).basePackages());

    @Test
    void the_mcp_gateway_screen_gets_the_admin_shell() {
        // The one that moved: mc-mcp-gateway-admin-rest became
        // mc-mcp-gateway-admin-ui-rest, and its package gained ".ui".
        assertThat(AdminUiEndpointConfig.isScreen(McpServerUiService.class))
                .as("AdminUiEndpointConfig.SCREENS must cover %s", McpServerUiService.class.getPackageName())
                .isTrue();
    }

    @Test
    void the_other_embedded_screens_keep_it_too() {
        assertThat(AdminUiEndpointConfig.isScreen(ProfileUiService.class)).as("admin UI").isTrue();
        assertThat(WRAPPED.test(WorkflowAdminUiController.class)).as("workflow admin").isTrue();
        assertThat(AdminUiEndpointConfig.isScreen(RegistrySourceUiService.class)).as("registry").isTrue();
        assertThat(AdminUiEndpointConfig.isScreen(ChatSessionUiService.class)).as("chat").isTrue();
    }
}
