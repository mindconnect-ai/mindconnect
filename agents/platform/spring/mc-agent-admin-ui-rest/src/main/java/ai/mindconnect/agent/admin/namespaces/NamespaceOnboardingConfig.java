package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Admin UI namespaces: makes what brings a user into a namespace, the host-to-namespace mapping,
 * the onboarding and their own namespace.
 */
@Configuration(proxyBeanMethods = false)
public class NamespaceOnboardingConfig {

    @Bean
    BrandHostNamespaceResolver brandHostNamespaceResolver(BrandingProperties branding) {
        return new BrandHostNamespaceResolver(branding);
    }

    @Bean
    NamespaceOnboarding namespaceOnboarding(NamespaceService namespaceService, UserService userService,
                                            BrandingProperties branding, HostNamespaceResolver hostNamespaceResolver) {
        return new NamespaceOnboarding(namespaceService, userService, branding, hostNamespaceResolver);
    }

    @Bean
    PersonalNamespace personalNamespace(NamespaceService namespaceService, UserService userService,
                                        NamespaceCreatorPolicy namespaceCreatorPolicy) {
        return new PersonalNamespace(namespaceService, userService, namespaceCreatorPolicy);
    }
}
