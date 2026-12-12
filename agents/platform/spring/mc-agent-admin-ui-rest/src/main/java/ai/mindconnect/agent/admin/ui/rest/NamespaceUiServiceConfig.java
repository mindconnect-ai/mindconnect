package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.api.service.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.agent.admin.ui.profile.ProfileNamespaceUiService;
import ai.mindconnect.agent.starter.namespace.NamespaceSelection;
import ai.mindconnect.ui.endpoint.UiHandler;
import ai.mindconnect.ui.endpoint.UiRequest;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.spring.UiEndpointFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Makes the UI services of the namespaces the signed-in user works in: the namespaces screen, and which namespaces a
 * page offers under the address the request came in on. After a switch the session forgets its namespace, so the
 * next request takes the one the user just chose.
 */
@Configuration
public class NamespaceUiServiceConfig {

    @Bean
    NamespaceOffer namespaceOffer(NamespaceService namespaceService, HostNamespaceResolver hostNamespaceResolver,
                                  ScopeSupplier scope) {
        return new NamespaceOffer(namespaceService, hostNamespaceResolver, scope, NamespaceUiServiceConfig::currentHost);
    }

    @Bean
    NamespaceUiService namespaceUiService(NamespaceService namespaceService, UserRepository userRepository,
                                          UserService userService, NamespaceMemberService namespaceMemberService,
                                          PersonalNamespace personal, NamespaceOffer offer) {
        return new NamespaceUiService(namespaceService, userRepository, userService, namespaceMemberService, personal, offer);
    }

    private static String currentHost() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }

    @Bean
    UiEndpointFilter forgetSessionNamespaceAfterSwitch() {
        return UiEndpointFilter.of(NamespaceUiServiceConfig::changesNamespace, NamespaceUiServiceConfig::forgetSessionNamespace);
    }

    static boolean changesNamespace(Class<?> type) {
        return type == NamespaceUiService.class || type == ProfileNamespaceUiService.class;
    }

    static UiResponse forgetSessionNamespace(UiRequest request, UiHandler next) throws Exception {
        UiResponse response = next.handle(request);
        if (response instanceof UiResponse.Navigate) {
            request.session().remove(NamespaceSelection.SESSION_KEY);
        }
        return response;
    }
}
