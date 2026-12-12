package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.api.service.NamespaceMemberService;
import ai.mindconnect.agent.api.service.connection.ToolConnectionService;
import ai.mindconnect.agent.api.service.connection.UserToolAccount;
import ai.mindconnect.agent.admin.ui.profile.ApiTokenUiService;
import ai.mindconnect.agent.admin.ui.profile.ConnectionUiService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.agent.admin.ui.profile.ProfileUiService;
import ai.mindconnect.agent.admin.ui.profile.UserMemoryUiService;
import ai.mindconnect.agent.admin.ui.profile.UserToolUiService;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
import ai.mindconnect.agent.tools.usermemory.UserMemoryService;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.spring.UiRequestCustomizer;
import ai.mindconnect.user.port.in.ApiTokenService;
import ai.mindconnect.user.port.in.UserService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.util.Optional;

/**
 * Makes the UI services of the signed-in user's profile and of what they keep in their own account: connections,
 * tools, variables, API tokens, their namespaces, and what agents remember about them; and the name and address
 * the sign-in gave, for the profile page.
 */
@Configuration
public class AccountUiServiceConfig {

    @Bean
    ConnectionUiService connectionUiService(ToolConnectionService toolConnectionService) {
        return new ConnectionUiService(toolConnectionService);
    }

    @Bean
    UserToolUiService userToolUiService(UserToolAccount userToolAccount) {
        return new UserToolUiService(userToolAccount);
    }

    @Bean
    UserMemoryUiService userMemoryUiService(ObjectProvider<PluginRegistry> registry) {
        Optional<PluginRegistry> found = registry.stream().findFirst();
        Optional<UserMemoryService> memory = found.flatMap(plugins -> plugins.find(UserMemoryService.class));
        Optional<AgentManagement> agentManagement = found.flatMap(plugins -> plugins.find(AgentManagement.class));
        return new UserMemoryUiService(() -> memory, () -> agentManagement);
    }

    @Bean
    ApiTokenUiService apiTokenUiService(ApiTokenService apiTokenService,
                                        @Value("${mindconnect.auth.enabled:false}") boolean authEnabled) {
        return new ApiTokenUiService(apiTokenService, Clock.systemUTC(), AccountUiServiceConfig::baseUrl, authEnabled);
    }

    @Bean
    ProfileUiService profileUiService(UserService userService, NamespaceOffer offer, ApiTokenUiService apiTokenUiService,
                                      ConnectionUiService connectionUiService, UserToolUiService userToolUiService,
                                      UserMemoryUiService userMemoryUiService,
                                      ObjectProvider<UserTimeZone> userTimeZone) {
        return new ProfileUiService(userService, offer, apiTokenUiService, connectionUiService, userToolUiService,
                userMemoryUiService, userTimeZone.getIfAvailable(UserTimeZone::system));
    }

    @Bean
    ProfileNamespaceUiService profileNamespaceUiService(NamespaceService namespaceService, NamespaceOffer offer,
                                                        NamespaceUiService namespaceUiService) {
        return new ProfileNamespaceUiService(namespaceService, offer, namespaceUiService);
    }

    private static String baseUrl() {
        try {
            return ServletUriComponentsBuilder.fromCurrentContextPath().toUriString();
        } catch (IllegalStateException outsideARequest) {
            return "https://<host>";
        }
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
}
