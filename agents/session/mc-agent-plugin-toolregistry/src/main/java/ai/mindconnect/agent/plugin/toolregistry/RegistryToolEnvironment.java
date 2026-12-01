package ai.mindconnect.agent.plugin.toolregistry;

import java.util.Optional;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.plugin.PluginRegistry;

/** The {@link ToolEnvironment} of a plugin registry: its services, then the host's, and its settings. */
final class RegistryToolEnvironment {

    private RegistryToolEnvironment() {
    }

    static void install(PluginRegistry registry) {
        // The installation's settings under the tools' own keys, unless the host says otherwise.
        registry.provideDefault(ToolSettingSource.class, () -> key -> ToolSetting.of(registry, key));
        registry.provideDefault(HostServiceSource.class, () -> type -> Optional.empty());
        // Asked at call time, not now: services arrive after this plugin is installed.
        registry.provide(ToolEnvironment.class, () -> MapToolEnvironment.builder()
                .services(type -> {
                    Optional<?> own = registry.find(type);
                    return own.isPresent() ? own : registry.get(HostServiceSource.class).find(type);
                })
                .strings(key -> registry.get(ToolSettingSource.class).get(key))
                .settings(registry::setting)
                .build());
    }
}
