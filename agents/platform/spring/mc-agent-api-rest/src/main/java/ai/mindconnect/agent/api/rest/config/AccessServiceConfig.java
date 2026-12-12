package ai.mindconnect.agent.api.rest.config;

import ai.mindconnect.agent.api.service.AccessService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The groups and grants of the caller's namespace, for the REST API and the Admin UI alike. */
@Configuration(proxyBeanMethods = false)
public class AccessServiceConfig {

    @Bean
    AccessService accessService(ManagementRuntime runtime, ScopeSupplier scope) {
        return new AccessService(runtime, scope::get);
    }
}
