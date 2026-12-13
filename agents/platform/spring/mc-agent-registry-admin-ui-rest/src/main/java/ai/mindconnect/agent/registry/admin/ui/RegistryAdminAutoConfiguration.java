package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.port.in.RegistryService;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/** Registry admin UI: adds the registry screens to a host that has a registry service. */
@AutoConfiguration
@AutoConfigureAfter(name = RegistryAdminAutoConfiguration.REGISTRY_ADAPTER_CONFIG)
public class RegistryAdminAutoConfiguration {

    static final String REGISTRY_ADAPTER_CONFIG =
            "ai.mindconnect.agent.starter.registry.RegistryAutoConfiguration";

    @Bean
    @ConditionalOnBean(RegistryService.class)
    @ConditionalOnMissingBean
    public RegistrySourceUiService registryUiService(RegistryService registry) {
        return new RegistrySourceUiService(registry);
    }

    @Bean
    @ConditionalOnBean(RegistryService.class)
    @ConditionalOnMissingBean
    public RegistryCatalogUiService registryCatalogUiService(RegistryService registry, RegistrySourceUiService registryScreen) {
        return new RegistryCatalogUiService(registry, registryScreen);
    }
}
