package ai.mindconnect.agent.starter.registry;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import ai.mindconnect.agent.registry.adapter.initialdata.InitialRegistrySourcesPlugin;
import ai.mindconnect.agent.registry.plugin.RegistryInstallerSource;
import ai.mindconnect.agent.registry.plugin.RegistryPlugin;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Brings the agent registries onto the class path: the runtime finds the {@link RegistryPlugin}, the
 * store of the sources where {@code mindconnect.persistence} keeps them and the GitHub client there. This
 * starter adds what only the application knows, and lifts the service into the context.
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
@Import(RegistryAutoConfiguration.Exports.class)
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

    /** The registry's service, for the application's own beans; the rest is in {@code RuntimeExports} of the session starter. */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(RegistryExport.of("registryService", RegistryService.class).unlessPresent());
        }
    }
}
