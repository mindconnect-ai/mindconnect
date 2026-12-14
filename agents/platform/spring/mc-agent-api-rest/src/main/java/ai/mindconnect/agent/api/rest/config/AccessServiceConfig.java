package ai.mindconnect.agent.api.rest.config;

import ai.mindconnect.agent.api.service.access.AccessApiService;
import ai.mindconnect.agent.api.service.access.AccessEditingService;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The groups and grants of the caller's namespace, for the REST API and the Admin UI alike. */
@Configuration(proxyBeanMethods = false)
public class AccessServiceConfig {

    @Bean
    AccessEditingService accessEditingService(ManagementRuntime runtime) {
        return new AccessEditingService(runtime);
    }

    @Bean
    AccessApiService accessApiService(AccessEditingService accessEditingService) {
        return new AccessApiService(accessEditingService);
    }
}
