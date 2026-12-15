package ai.mindconnect.agent.plugin.toolregistry;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.service.MapToolEnvironment;
import ai.mindconnect.plugin.PluginRegistry;

/** The {@link ToolEnvironment} of a plugin registry: its services and its settings. */
final class RegistryToolEnvironment {

    private RegistryToolEnvironment() {
    }

    static void install(PluginRegistry registry) {
        // The installation's settings under the tools' own keys, unless the host says otherwise.
        registry.provideDefault(ToolSettingSource.class, () -> key -> ToolSetting.of(registry, key));
        // Asked at call time, not now: services arrive after this plugin is installed.
        registry.provide(ToolEnvironment.class, () -> MapToolEnvironment.builder()
                .services(registry::find)
                .strings(key -> registry.get(ToolSettingSource.class).get(key))
                .settings(registry::getSetting)
                .build());
    }
}
