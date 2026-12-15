package ai.mindconnect.agent.registry.admin.ui.rest;

import java.util.List;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.registry.admin.ui.RegistryCatalogUiService;
import ai.mindconnect.agent.registry.admin.ui.RegistrySourceUiService;
import ai.mindconnect.agent.registry.port.in.RegistryService;

/** Registry admin UI: adds the registry screens to the admin UI of a host whose runtime has a registry service. */
@AutoConfiguration
public class RegistryAdminAutoConfiguration {

    @Bean
    AdminEndpointContribution registryScreens() {
        return runtime -> runtime.find(RegistryService.class).map(RegistryAdminAutoConfiguration::screens)
                .orElse(List.of());
    }

    static List<Object> screens(RegistryService registry) {
        RegistrySourceUiService registryScreen = new RegistrySourceUiService(registry);
        return List.of(registryScreen, new RegistryCatalogUiService(registry, registryScreen));
    }
}
