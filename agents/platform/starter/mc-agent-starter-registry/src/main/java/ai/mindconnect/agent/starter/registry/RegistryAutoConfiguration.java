package ai.mindconnect.agent.starter.registry;

import ai.mindconnect.agent.registry.service.DefaultRegistryService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.registry.adapter.file.FileRegistrySourceRepository;
import ai.mindconnect.agent.registry.adapter.github.GitHubRegistryClient;
import ai.mindconnect.agent.registry.adapter.initialdata.InitialRegistrySources;
import ai.mindconnect.agent.registry.adapter.installer.AgentDefinitionInstaller;
import ai.mindconnect.agent.registry.adapter.installer.LlmConfigInstaller;
import ai.mindconnect.agent.registry.adapter.installer.SkillInstaller;
import ai.mindconnect.agent.registry.adapter.pg.PgRegistrySourceRepository;
import ai.mindconnect.agent.registry.domain.RegistrySource;
import ai.mindconnect.agent.registry.port.out.RegistryClient;
import ai.mindconnect.agent.registry.port.out.RegistryInstaller;
import ai.mindconnect.agent.registry.port.out.RegistrySourceRepository;
import ai.mindconnect.agent.registry.port.in.RegistryService;
import ai.mindconnect.agent.management.api.port.in.AgentManagement;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.management.api.port.out.LlmConfigRepository;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Consumer;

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
 * <p>Ordered after the persistence starters: the installers are conditional on
 * the repositories those register, and a {@code @ConditionalOnBean} evaluated
 * before them finds nothing — the screen then offers every entry and can
 * import none.
 */
@AutoConfiguration(afterName = {
        "ai.mindconnect.agent.starter.file.FilePersistenceAutoConfiguration",
        "ai.mindconnect.agent.starter.postgres.PostgresPersistenceConfig",
        "ai.mindconnect.agent.starter.session.engine.SessionAutoConfiguration"})
@ConditionalOnProperty(prefix = "mindconnect.registry", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class RegistryAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(RegistryAutoConfiguration.class);

    /** The files, bound once to the namespace start-up seeds into. */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "file", matchIfMissing = true)
    public RegistrySourceRepository registrySourceRepository(
            @Value("${mindconnect.data.base-dir:./data}") String dataBaseDir,
            @Value("${mindconnect.registry.default-source:}") String defaultSource,
            ObjectProvider<ScopeSupplier> scope,
            @Value("${mindconnect.namespace:local}") String defaultNamespace,
            JsonMapperFactory json) {
        // Fixed to the namespace start-up works in, until registry sources work per namespace like the stores.
        ScopeSupplier current = scope.getIfAvailable(() -> ScopeSupplier.fixed(new Namespace(defaultNamespace)));
        Namespace startup = StartupScope.call(current, new Namespace(defaultNamespace), current::namespace);
        FileRegistrySourceRepository repository = new FileRegistrySourceRepository(
                Path.of(dataBaseDir), ScopeSupplier.fixed(startup), json);
        InitialRegistrySources.install(repository, InitialRegistrySources.LOCATION, json);
        seed(repository, defaultSource);
        return repository;
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "postgres")
    static class Postgres {

        /**
         * One row per registry in {@code mc_registry_source}, on the
         * persistence starter's {@code Sql}, in the namespace the scope names
         * per call like the stores. A namespace's first use imports the files
         * it kept under {@code <mindconnect.data.base-dir>/<namespace>/system/registries/}
         * when it has no row yet — read directly, the file store is never
         * opened — and then seeds what the file store seeds on every start.
         */
        @Bean
        @ConditionalOnMissingBean(RegistrySourceRepository.class)
        RegistrySourceRepository pgRegistrySourceRepository(
                Sql mindconnectSql,
                @Value("${mindconnect.data.base-dir:./data}") String dataBaseDir,
                @Value("${mindconnect.registry.default-source:}") String defaultSource,
                ObjectProvider<ScopeSupplier> scope,
                @Value("${mindconnect.namespace:local}") String defaultNamespace,
                JsonMapperFactory json) {
            Path storage = Path.of(dataBaseDir);
            ScopeSupplier current = scope.getIfAvailable(() -> ScopeSupplier.fixed(new Namespace(defaultNamespace)));
            Consumer<Namespace> prepare = ns -> {
                var repository = new PgRegistrySourceRepository(mindconnectSql, ScopeSupplier.fixed(ns));
                repository.importFiles(FileRegistrySourceRepository.directory(storage, ns));
                InitialRegistrySources.install(repository, InitialRegistrySources.LOCATION, json);
                seed(repository, defaultSource);
            };
            PgRegistrySourceRepository repository = new PgRegistrySourceRepository(mindconnectSql, current).initSchema();
            if (current instanceof ThreadBoundScopeSupplier bound) {
                bound.onBind(new NamespaceFirstUse("Registry sources", prepare));
            } else {
                prepare.accept(current.namespace());
            }
            return repository;
        }
    }

    /**
     * Adds the configured default registry unless it is already there. Only
     * ever adds: an operator who deleted it meant to, and a start that puts it
     * back would be a bug report.
     */
    private static void seed(RegistrySourceRepository repository, String defaultSource) {
        if (defaultSource == null || defaultSource.isBlank()) {
            return;
        }
        try {
            RegistrySource source = RegistrySource.of(defaultSource);
            if (repository.findById(source.id()).isEmpty() && repository.findAll().isEmpty()) {
                repository.save(source);
                log.info("Seeded the default registry {}", source.coordinates());
            }
        } catch (RuntimeException e) {
            log.warn("mindconnect.registry.default-source '{}' is not a registry: {}",
                    defaultSource, e.getMessage());
        }
    }

    @Bean
    @ConditionalOnBean(SkillRepository.class)
    @ConditionalOnMissingBean
    public SkillInstaller skillRegistryInstaller(SkillRepository repository) {
        return new SkillInstaller(repository);
    }

    @Bean
    @ConditionalOnMissingBean
    public RegistryClient registryClient(
            @Value("${mindconnect.registry.cache-ttl:PT10M}") Duration cacheTtl,
            @Value("${mindconnect.registry.timeout:PT20S}") Duration timeout,
            JsonMapperFactory json) {
        return new GitHubRegistryClient(cacheTtl, timeout, json);
    }

    @Bean
    @ConditionalOnBean(LlmConfigRepository.class)
    @ConditionalOnMissingBean
    public LlmConfigInstaller llmConfigRegistryInstaller(LlmConfigRepository repository, JsonMapperFactory json) {
        return new LlmConfigInstaller(repository, json);
    }

    @Bean
    @ConditionalOnBean(AgentManagement.class)
    @ConditionalOnMissingBean
    public AgentDefinitionInstaller agentDefinitionRegistryInstaller(AgentManagement agents, JsonMapperFactory json) {
        return new AgentDefinitionInstaller(agents, json);
    }

    /**
     * The service over whatever installers the host assembled — the three here,
     * plus any another module contributed (the workflow installer lives with
     * the workflow tools). A host with no installers at all still gets the
     * service: browsing a registry is useful before anything can be installed,
     * and every entry then reports why it cannot be.
     *
     * <p>Built in the start-up scope: the service counts the sources as it
     * starts, and a store that works per namespace needs a namespace to count in.
     */
    @Bean
    @ConditionalOnMissingBean
    public RegistryService registryService(RegistrySourceRepository sources, RegistryClient client,
                                           ObjectProvider<RegistryInstaller> installers,
                                           ObjectProvider<ScopeSupplier> scope,
                                           @Value("${mindconnect.namespace:local}") String defaultNamespace) {
        return StartupScope.call(scope.getIfAvailable(), new Namespace(defaultNamespace),
                () -> new DefaultRegistryService(sources, client, installers.orderedStream().toList()));
    }
}
