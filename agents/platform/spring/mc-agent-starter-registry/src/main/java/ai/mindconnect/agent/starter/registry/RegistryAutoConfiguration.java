package ai.mindconnect.agent.starter.registry;

import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import ai.mindconnect.agent.registry.adapter.file.FileRegistrySourcePlugin;
import ai.mindconnect.agent.registry.adapter.github.GitHubRegistryClientPlugin;
import ai.mindconnect.agent.registry.adapter.initialdata.InitialRegistrySourcesPlugin;
import ai.mindconnect.agent.registry.adapter.pg.PgRegistrySourcePlugin;
import ai.mindconnect.agent.registry.plugin.RegistryInstallerSource;
import ai.mindconnect.agent.registry.plugin.RegistryPlugin;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Installs the registry plugins ({@link RegistryPlugin} and the store, seed and
 * client plugins beside it) and lifts the service, the sources and the client
 * into the context.
 *
 * <p>On by default: nothing is read until somebody opens the screen.
 * {@code mindconnect.registry.enabled=false} takes it away for an installation
 * that wants no outbound calls even as a possibility.
 * {@code mindconnect.registry.default-source} ({@code owner/repo[@ref][:index-path]})
 * seeds one source on first start, so a deployment can point a fresh installation
 * at its own catalogue without shipping a file.
 */
@AutoConfiguration(afterName = {
        "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration",
        "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig",
        "ai.mindconnect.agent.starter.session.SessionAutoConfiguration"})
@ConditionalOnProperty(prefix = "mindconnect.registry", name = "enabled",
        havingValue = "true", matchIfMissing = true)
@Import(RegistryAutoConfiguration.Exports.class)
public class RegistryAutoConfiguration {

    /**
     * The registry's plugins, in the order the seeds run: the sources where {@code mindconnect.persistence}
     * keeps them — on Postgres the files a namespace kept are taken over first — then the registries the
     * class path brings, then the GitHub client and the application's own installers.
     */
    @Bean
    Plugin registryPlugins(Environment environment, ObjectProvider<RegistryInstaller> installers) {
        boolean postgres = "postgres".equals(environment.getProperty("mindconnect.persistence.kind",
                environment.getProperty("mindconnect.persistence", "file")));
        return new Plugin() {
            @Override
            public String name() {
                return "registry-host";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.install(new RegistryPlugin());
                registry.install(postgres ? new PgRegistrySourcePlugin() : new FileRegistrySourcePlugin());
                registry.install(new InitialRegistrySourcesPlugin(
                        InitialDataPatternResolver.resolve(InitialRegistrySourcesPlugin.LOCATION)));
                registry.install(new GitHubRegistryClientPlugin());
                // Asked when the service is made, after the runtime is built: an installer may need its services.
                registry.provide(RegistryInstallerSource.class, () -> () -> installers.orderedStream().toList());
            }
        };
    }

    /** The registry's service, its sources and its client, for the application's own beans. */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            boolean postgres = "postgres".equals(environment.getProperty("mindconnect.persistence.kind",
                environment.getProperty("mindconnect.persistence", "file")));
            return List.of(
                    RegistryExport.of(postgres ? "pgRegistrySourceRepository" : "registrySourceRepository",
                            RegistrySourceRepository.class).unlessPresent(),
                    RegistryExport.of("registryClient", RegistryClient.class).unlessPresent(),
                    RegistryExport.of("registryService", RegistryService.class).unlessPresent());
        }
    }
}
