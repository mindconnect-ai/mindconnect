package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.service.NamespaceMemberService;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceUiService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.user.port.out.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Makes the UI services of the namespaces the signed-in user works in: the namespaces screen, and which namespaces a
 * page offers under the address the request came in on.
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

    /** The host in the address bar, or null off a request thread. */
    private static String currentHost() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }
}
