package ai.mindconnect.agent.starter.registry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.registry.adapter.initialdata.InitialRegistrySourcesPlugin;
import ai.mindconnect.agent.registry.plugin.RegistryInstallerSource;
import ai.mindconnect.agent.registry.plugin.RegistryPlugin;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Brings the agent registries onto the class path: the runtime finds the {@link RegistryPlugin}, the
 * store of the sources where {@code mindconnect.persistence} keeps them and the GitHub client there. This
 * starter adds what only the application knows.
 *
 * <p>On by default: nothing is read until somebody opens the screen.
 * {@code mindconnect.registry.enabled=false} takes it away for an installation
 * that wants no outbound calls even as a possibility.
 * {@code mindconnect.registry.default-source} ({@code owner/repo[@ref][:index-path]})
 * seeds one source on first start, so a deployment can point a fresh installation
 * at its own catalogue without shipping a file.
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "mindconnect.registry", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class RegistryAutoConfiguration {

    /**
     * What only the application has: the registries the class path ships, which Spring's resource patterns
     * find, seeded after the files a namespace kept; and the application's own installers, asked when the
     * service is made, after the runtime is built, because an installer may need its services.
     */
    @Bean
    Plugin registryHost(ObjectProvider<RegistryInstaller> installers) {
        return new Plugin() {
            @Override
            public String name() {
                return "registry-host";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.install(new InitialRegistrySourcesPlugin(
                        InitialDataPatternResolver.resolve(InitialRegistrySourcesPlugin.LOCATION)));
                registry.provide(RegistryInstallerSource.class, () -> () -> installers.orderedStream().toList());
            }
        };
    }
}
