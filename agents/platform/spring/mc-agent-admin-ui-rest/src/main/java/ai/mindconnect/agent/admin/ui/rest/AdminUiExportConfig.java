package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.branding.BrandedDocuments;
import ai.mindconnect.agent.admin.chat.AdminChatConnectionSource;
import ai.mindconnect.agent.admin.chat.AdminChatHost;
import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.ui.endpoint.UiAppShell;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Admin UI: what Spring or another module calls of the {@link AdminUi}: the sign-in a screen shows, the branded SPA
 * shell, the seeding once every bean is there, what the admin adds to the embedded chat and the access dialogs other
 * modules' screens open.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiExportConfig {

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
    UiAppShell spaShell(AdminUi adminUi) {
        BrandedDocuments brandedDocuments = adminUi.brandedDocuments();
        return (request, page) -> UiResponse.html(brandedDocuments.index(request.host()));
    }

    @Bean
    SmartInitializingSingleton namespaceSeedingOnFirstUse(AdminUi adminUi) {
        return adminUi.installationAdminUi().namespaceSeeding()::seedOnFirstUse;
    }

    @Bean
    AdminChatConnectionSource adminChatConnectionSource(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatConnectionSource();
    }

    @Bean
    AdminChatHost adminChatHost(AdminUi adminUi) {
        return adminUi.profileAdminUi().adminChatHost();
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
