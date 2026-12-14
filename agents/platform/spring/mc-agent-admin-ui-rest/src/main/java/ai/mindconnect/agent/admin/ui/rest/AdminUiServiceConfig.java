package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.ui.AdminUi;
import ai.mindconnect.agent.admin.ui.agent.AgentToolPickerUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentToolTestUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentToolUiService;
import ai.mindconnect.agent.admin.ui.agent.AgentUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigFormUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigTestUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmConfigUiService;
import ai.mindconnect.agent.admin.ui.llm.LlmPriceUiService;
import ai.mindconnect.agent.admin.ui.memory.UserMemoryAdminUiService;
import ai.mindconnect.agent.admin.ui.namespace.AccessUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.skill.SkillUiService;
import ai.mindconnect.agent.admin.ui.tool.ToolCatalogUiService;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.workflow.admin.ui.WorkflowAccessDialog;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

/**
 * Admin UI: hands the agent and LLM screens of the {@link AdminUi} to Spring, with the sign-in they show and
 * the access dialogs other modules' screens open.
 */
@Configuration(proxyBeanMethods = false)
public class AdminUiServiceConfig {

    @Bean
    AgentUiService agentUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().agentUiService();
    }

    @Bean
    AgentToolUiService agentToolUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().agentToolUiService();
    }

    @Bean
    AgentToolPickerUiService agentToolPickerUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().agentToolPickerUiService();
    }

    @Bean
    AgentToolTestUiService agentToolTestUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().agentToolTestUiService();
    }

    @Bean
    UserMemoryAdminUiService userMemoryAdminUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().userMemoryAdminUiService();
    }

    @Bean
    SkillUiService skillUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().skillUiService();
    }

    @Bean
    ToolCatalogUiService toolCatalogUiService(AdminUi adminUi) {
        return adminUi.agentAdminUi().toolCatalogUiService();
    }

    @Bean
    LlmConfigUiService llmConfigUiService(AdminUi adminUi) {
        return adminUi.llmAdminUi().llmConfigUiService();
    }

    @Bean
    LlmConfigFormUiService llmConfigFormUiService(AdminUi adminUi) {
        return adminUi.llmAdminUi().llmConfigFormUiService();
    }

    @Bean
    LlmConfigTestUiService llmConfigTestUiService(AdminUi adminUi) {
        return adminUi.llmAdminUi().llmConfigTestUiService();
    }

    @Bean
    LlmPriceUiService llmPriceUiService(AdminUi adminUi) {
        return adminUi.llmAdminUi().llmPriceUiService();
    }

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
