package ai.mindconnect.agent.registry.admin.ui;

import ai.mindconnect.agent.registry.port.in.RegistryService;

import java.util.List;

/** The registry's admin screens, made of one {@link RegistryService}; a host mounts them where its admin UI takes screens. */
public final class RegistryAdminUi {

    private RegistryAdminUi() {
    }

    /** The catalog screen links back to the source screen, so the two are made together. */
    public static List<Object> screens(RegistryService registry) {
        RegistrySourceUiService registryScreen = new RegistrySourceUiService(registry);
        return List.of(registryScreen, new RegistryCatalogUiService(registry, registryScreen));
    }
}
