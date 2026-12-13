package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Admin UI: makes the UI services through the {@link AdminUiServiceRegistrar}, the sign-in they show and
 * the access dialogs other modules' screens open.
 */
@Configuration
@Import(AdminUiServiceRegistrar.class)
public class AdminUiServiceConfig {

    @Bean
    UiRequestCustomizer signInOfTheRequest() {
        return (http, request) -> {
            if (http.getUserPrincipal() instanceof Authentication signedIn
                    && signedIn.getPrincipal() instanceof OidcUser user) {
                request.value(ProfileUiService.SIGN_IN_NAME, user.getFullName());
                request.value(ProfileUiService.SIGN_IN_EMAIL, user.getEmail());
            }
        };
    }

    @Bean
    public static McpServerAccessDialog mcpServerAccessDialog() {
        return new McpServerAccessDialog(AccessUiService.API + "/mcp-servers");
    }

    @Bean
    public static WorkflowAccessDialog workflowAccessDialog() {
        return new WorkflowAccessDialog(AccessUiService.API + "/workflows");
    }
}
