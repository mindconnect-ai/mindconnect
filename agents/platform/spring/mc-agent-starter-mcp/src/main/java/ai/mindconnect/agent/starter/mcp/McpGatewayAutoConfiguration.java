package ai.mindconnect.agent.starter.mcp;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;

import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.common.crypto.SecretCipher;
import ai.mindconnect.initialdata.spring.InitialDataPatternResolver;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.adapter.catalog.DockerMcpCatalog;
import ai.mindconnect.mcp.gateway.adapter.encryption.EncryptingMcpServerRepository;
import ai.mindconnect.mcp.gateway.adapter.file.FileMcpStoreFactory;
import ai.mindconnect.mcp.gateway.config.BundledMcpRegistrations;
import ai.mindconnect.mcp.gateway.service.McpStartPolicy;
import ai.mindconnect.mcp.gateway.service.LocalMcpGateway;
import ai.mindconnect.mcp.gateway.service.LocalMcpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.in.McpCatalog;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.mcp.gateway.port.out.McpDiscoveryStore;
import ai.mindconnect.mcp.gateway.port.out.McpServerRepository;
import ai.mindconnect.mcp.gateway.port.out.McpStoreFactory;
import ai.mindconnect.mcp.proxy.McpProxy;
import ai.mindconnect.mcp.proxy.McpSessionRegistry;
import ai.mindconnect.mcp.proxy.SdkMcpProxy;
import ai.mindconnect.plugin.PluginRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Wires the in-process gateway when this module is on the classpath. A host
 * that wants a different implementation — a client against a gateway server,
 * a stub in a test — defines its own {@link McpGateway} bean and this one
 * backs off.
 *
 * <p>On files both MCP stores live in the namespace's configuration folder
 * ({@code <namespace>/system/mcp-servers}, {@code <namespace>/system/mcp-schema-cache});
 * a {@link McpStoreFactory} bean replaces them.
 */
@AutoConfiguration
@ConditionalOnProperty(prefix = "mindconnect.mcp", name = "enabled", havingValue = "true", matchIfMissing = true)
public class McpGatewayAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(McpGatewayAutoConfiguration.class);

    static final String AUTH_ENABLED = "mindconnect.auth.enabled";

    static Path storageRoot(String dataBaseDir) {
        return Path.of(dataBaseDir);
    }

    /**
     * The registrations, in the namespace of the call. The default namespace is
     * seeded here, before anything is served, because the first tool lookup happens
     * while the tool registry is being built; existing files are never overwritten.
     * With the runtime's encryption key ({@code mindconnect.encryption.secret-key}) the values of
     * {@code env} and {@code headers} are stored encrypted.
     */
    @Bean
    @ConditionalOnMissingBean({McpServerRepository.class, McpGateway.class})
    public McpServerRepository mcpServerRepository(
            Environment environment,
            ObjectProvider<ScopeSupplier> scope,
            ObjectProvider<McpStoreFactory> stores,
            // The installation's default namespace: start-up works there when nothing else is bound.
            @Value("${mindconnect.namespace:local}") String defaultNamespace,
            @Value("${mindconnect.data.base-dir:./data}") String dataBaseDir,
            JsonMapperFactory json,
            ObjectProvider<PluginRegistry> registry) {
        ScopeSupplier current = scope.getIfAvailable(ScopeSupplier::local);
        McpServerRepository stored = stores.getIfAvailable(() -> fileStores(environment, dataBaseDir, json))
                .serverRepository(current);
        McpServerRepository repository = Optional.ofNullable(registry.getIfAvailable())
                .flatMap(found -> found.find(SecretCipher.class))
                .<McpServerRepository>map(key -> new EncryptingMcpServerRepository(stored, key))
                .orElse(stored);
        StartupScope.run(current, new Namespace(defaultNamespace),
                () -> BundledMcpRegistrations.seed(repository,
                        InitialDataPatternResolver.resolve("classpath:initial-data/mcp-servers/*.json"), json));
        return repository;
    }

    /** Once the context is up, what was stored in plain is stored encrypted, in every namespace. */
    @Bean
    McpServerValueEncryption mcpServerValueEncryption(ListableBeanFactory beanFactory,
            @Value("${mindconnect.namespace:local}") String defaultNamespace) {
        return new McpServerValueEncryption(beanFactory, new Namespace(defaultNamespace));
    }

    /**
     * Registrations and discovery cache as files — unless a {@link McpStoreFactory}
     * bean says otherwise. Postgres persistence without one (its adapter not on
     * the classpath) keeps the files, and says so.
     */
    private static McpStoreFactory fileStores(Environment environment, String dataBaseDir, JsonMapperFactory json) {
        if ("postgres".equals(environment.getProperty("mindconnect.persistence.kind",
                environment.getProperty("mindconnect.persistence", "file")))) {
            log.warn("mindconnect.persistence=postgres, but no Postgres store for MCP registrations "
                    + "(mc-mcp-gateway-pg) on the classpath — they stay in files under {}", dataBaseDir);
        }
        return new FileMcpStoreFactory(storageRoot(dataBaseDir), json);
    }

    /**
     * The catalog to suggest servers from. Off unless enabled: it fetches
     * from the internet, and an installation that does not want outbound
     * calls should not make one because a screen was opened.
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "mindconnect.mcp.catalog", name = "enabled", havingValue = "true")
    public McpCatalog mcpCatalog(
            @Value("${mindconnect.mcp.catalog.url:}") String url,
            @Value("${mindconnect.mcp.catalog.ttl:PT6H}") Duration ttl,
            @Value("${mindconnect.mcp.catalog.timeout:PT10S}") Duration timeout,
            JsonMapperFactory json) {
        return new DockerMcpCatalog(url, ttl, timeout, json);
    }

    @Bean
    @ConditionalOnMissingBean
    public McpProxy mcpProxy() {
        return new SdkMcpProxy();
    }

    @Bean(destroyMethod = "shutdown")
    @ConditionalOnMissingBean
    public McpSessionRegistry mcpSessionRegistry(McpProxy mcpProxy) {
        return new McpSessionRegistry(mcpProxy);
    }

    /**
     * The gateway, one for every namespace: what it discovers and the
     * connections it opens are those of the namespace of the call.
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(McpGateway.class)
    @ConditionalOnBean(McpServerRepository.class)
    public LocalMcpGateway mcpGateway(
            McpServerRepository repository,
            McpProxy mcpProxy,
            McpSessionRegistry mcpSessionRegistry,
            Environment environment,
            ObjectProvider<ScopeSupplier> scope,
            ObjectProvider<McpStoreFactory> stores,
            @Value("${mindconnect.data.base-dir:./data}") String dataBaseDir,
            @Value("${mindconnect.mcp.container-runtime:auto}") String containerRuntime,
            JsonMapperFactory json) {
        ScopeSupplier current = scope.getIfAvailable(ScopeSupplier::local);
        McpDiscoveryStore mcpDiscoveryStore = stores.getIfAvailable(() -> new FileMcpStoreFactory(storageRoot(dataBaseDir), json))
                .discoveryStore(current);
        // Whether process and docker targets start is the installation's call:
        // mindconnect.mcp.allow-process / allow-docker, unset following sign-in.
        return new LocalMcpGateway(repository, mcpProxy, mcpSessionRegistry, mcpDiscoveryStore, current,
                containerRuntime, startPolicy(environment));
    }

    /** The two flags, each defaulting to "on exactly while nobody has to sign in". */
    static McpStartPolicy startPolicy(Environment environment) {
        boolean signInOff = !environment.getProperty(AUTH_ENABLED, Boolean.class, false);
        return new McpStartPolicy(
                environment.getProperty(McpStartPolicy.ALLOW_PROCESS, Boolean.class, signInOff),
                environment.getProperty(McpStartPolicy.ALLOW_DOCKER, Boolean.class, signInOff));
    }

    /**
     * Administering the in-process gateway, and only that one: a host that
     * replaced the gateway gets no bean, so the screen's own condition fails.
     * Never return {@code null} here: Spring's {@code NullBean} would still
     * satisfy the screen's {@code @ConditionalOnBean}.
     *
     * <p><b>Must stay below {@link #mcpGateway}.</b> Within one configuration
     * class, {@code @ConditionalOnBean} only sees the bean methods declared
     * before it.
     *
     * <p>Its writes ask the runtime's access guard and tell its grant follower, found at each write.
     */
    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(LocalMcpGateway.class)
    public McpRegistryAdmin mcpRegistryAdmin(McpServerRepository repository, LocalMcpGateway gateway,
                                             ObjectProvider<PluginRegistry> registry) {
        return new LocalMcpRegistryAdmin(repository, gateway,
                () -> Optional.ofNullable(registry.getIfAvailable()).flatMap(found -> found.find(AccessGuard.class)),
                () -> Optional.ofNullable(registry.getIfAvailable()).flatMap(found -> found.find(AccessGrantFollower.class)));
    }
}
