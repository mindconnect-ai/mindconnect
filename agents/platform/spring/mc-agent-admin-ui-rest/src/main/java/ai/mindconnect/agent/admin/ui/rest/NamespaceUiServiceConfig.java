package ai.mindconnect.agent.admin.ui.rest;

import ai.mindconnect.agent.admin.namespaces.PersonalNamespace;
import ai.mindconnect.agent.admin.service.NamespaceMembers;
import ai.mindconnect.agent.admin.ui.service.NamespaceOffer;
import ai.mindconnect.agent.admin.ui.service.NamespaceUiService;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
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
    NamespaceOffer namespaceOffer(NamespaceService namespaceService, HostNamespaces hostNamespaces,
                                  ScopeSupplier scope) {
        return new NamespaceOffer(namespaceService, hostNamespaces, scope, NamespaceUiServiceConfig::currentHost);
    }

    @Bean
    NamespaceUiService namespaceUiService(NamespaceService namespaceService, UserRepository userRepository,
                                          UserService userService, NamespaceMembers members,
                                          PersonalNamespace personal, NamespaceOffer offer) {
        return new NamespaceUiService(namespaceService, userRepository, userService, members, personal, offer);
    }

    /** The host in the address bar, or null off a request thread. */
    private static String currentHost() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getServerName() : null;
    }
}
