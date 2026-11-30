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
import ai.mindconnect.agent.registry.adapter.initialdata.InitialRegistrySources;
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
 * Wires the registry into a host application: the store of configured
 * registries, the GitHub client, the installers for the entities this module
 * can see, and the service over them.
 *
 * <p>Off by nothing and on by default — reading a registry happens only when
 * somebody opens the screen, and an installation with no sources configured
 * reads nothing at all. {@code mindconnect.registry.enabled=false} takes the
 * whole thing away for an installation that wants no outbound calls even as a
 * possibility.
 *
 * <p>The registries an application ships with are files under
 * {@code initial-data/registries/} on its classpath, installed on start when
 * not configured yet — see {@link InitialRegistrySources}.
 * {@code mindconnect.registry.default-source} seeds one more on first start
 * ({@code owner/repo[@ref][:index-path]}) — how a deployment points a fresh
 * installation at its own catalogue without shipping a file.
 *
 * <p>Where the configured registries live follows
 * {@code mindconnect.persistence}: files under
 * {@code <mindconnect.data.base-dir>/<namespace>/system/registries/} by
 * default, rows of {@code mc_registry_source} on {@code postgres} — routed per
 * namespace, and without the file store's partition lock. A namespace's first
 * use on Postgres imports what its files held, once.
 *
 * <p>All of it is plugins of the runtime ({@link RegistryPlugin} and the store,
 * seed and client plugins beside it); this starter installs them and lifts the
 * service, the sources and the client into the context. The installers for
 * skills, LLM configurations and agents are the plugin's; an installer bean of
 * the application (the workflow installer) is added to them.
 */
@AutoConfiguration(afterName = {
        "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration",
        "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig",
        "ai.mindconnect.agent.starter.session.engine.SessionAutoConfiguration"})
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
        boolean postgres = "postgres".equals(environment.getProperty("mindconnect.persistence"));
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
                        InitialDataPatternResolver.resolve(InitialRegistrySources.LOCATION)));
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
            boolean postgres = "postgres".equals(environment.getProperty("mindconnect.persistence"));
            return List.of(
                    RegistryExport.of(postgres ? "pgRegistrySourceRepository" : "registrySourceRepository",
                            RegistrySourceRepository.class).unlessPresent(),
                    RegistryExport.of("registryClient", RegistryClient.class).unlessPresent(),
                    RegistryExport.of("registryService", RegistryService.class).unlessPresent());
        }
    }
}
