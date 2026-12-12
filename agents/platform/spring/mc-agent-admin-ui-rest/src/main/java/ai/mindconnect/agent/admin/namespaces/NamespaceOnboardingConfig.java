package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.admin.branding.BrandingProperties;
import ai.mindconnect.agent.starter.namespace.HostNamespaces;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Makes what brings a user into a namespace: which host stands for which, their onboarding, their own namespace. */
@Configuration(proxyBeanMethods = false)
public class NamespaceOnboardingConfig {

    @Bean
    BrandHostNamespaces brandHostNamespaces(BrandingProperties branding) {
        return new BrandHostNamespaces(branding);
    }

    @Bean
    NamespaceOnboarding namespaceOnboarding(NamespaceService namespaceService, UserService userService,
                                            BrandingProperties branding, HostNamespaces hosts) {
        return new NamespaceOnboarding(namespaceService, userService, branding, hosts);
    }

    @Bean
    PersonalNamespace personalNamespace(NamespaceService namespaceService, UserService userService,
                                        NamespaceCreators creators) {
        return new PersonalNamespace(namespaceService, userService, creators);
    }
}
