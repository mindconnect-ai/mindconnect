package ai.mindconnect.agent.starter.postgres;

import ai.mindconnect.credentials.oauth.OAuthProviderContributions;
import ai.mindconnect.credentials.oauth.OAuthFlow;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.user.service.PreferenceService;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.adapter.pg.PgCredentialsPlugin;
import ai.mindconnect.credentials.jackson.CredentialsJsonPlugin;
import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.agent.starter.session.export.RegistryExportRegistrar;
import ai.mindconnect.agent.starter.session.export.RegistryExport;
import ai.mindconnect.agent.starter.session.engine.PostgresStores;
import ai.mindconnect.agent.starter.postgres.pg.PostgresExports;
import ai.mindconnect.agent.starter.postgres.pg.PostgresPersistence;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Import;
import ai.mindconnect.agent.tool.port.out.TimeZones;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.out.UserToolRepository;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.user.adapter.pg.PgUserPlugin;
import ai.mindconnect.user.port.in.UserService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.AutoConfiguration;

import javax.sql.DataSource;

/**
 * Every repository port on Postgres, switched on by
 * {@code mindconnect.persistence=postgres}. The file stores carry the
 * matching {@code =file} condition, so exactly one set of beans exists.
 * Registered as a Spring Boot auto-configuration: having this module on the
 * classpath is enough, no {@code @Import} in the application.
 *
 * <p>One pooled {@link DataSource}; the runtime builds the one {@link Sql}
 * around its mapper from it — so a document in the database is the same JSON
 * the file store would have written — and every store creates its own tables
 * on start ({@code CREATE TABLE IF NOT EXISTS}; no migration tool).
 *
 * <p>Every store is one adapter whose statements match the namespace the
 * scope of the call names, when the namespace starter binds one.
 *
 * <pre>
 * mindconnect:
 *   persistence: postgres
 *   postgres:
 *     url: jdbc:postgresql://localhost:5432/mindconnect
 *     username: mindconnect
 *     password: …
 * </pre>
 */
@AutoConfiguration
@ConditionalOnProperty(name = "mindconnect.persistence", havingValue = "postgres")
@Import({PostgresPersistenceConfig.Exports.class, PostgresExports.class})
public class PostgresPersistenceConfig {

    private static final Logger log = LoggerFactory.getLogger(PostgresPersistenceConfig.class);

    @Bean(destroyMethod = "close")
    DataSource mindconnectDataSource(@Value("${mindconnect.postgres.url}") String url,
                                     @Value("${mindconnect.postgres.username:}") String username,
                                     @Value("${mindconnect.postgres.password:}") String password,
                                     @Value("${mindconnect.postgres.pool-size:10}") int poolSize) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        if (!username.isBlank()) config.setUsername(username);
        if (!password.isBlank()) config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setPoolName("mindconnect");
        log.info("Persistence: postgres at {}", url.replaceAll("password=[^&]*", "password=***"));
        return new HikariDataSource(config);
    }

    /** The runtime's stores in the database, in place of the files; the session starter installs them. */
    @Bean
    PostgresStores postgresStores(Environment environment) {
        return new PostgresStores(PostgresPersistence.plugins(environment));
    }

    // ── users ───────────────────────────────────────────────────────────────

    /**
     * The users, their API tokens, tools, notices and preferences as tables, installed
     * into the runtime: the runtime asks a user's zone and own variables, so it holds the
     * stores. Installation-wide, not per namespace: a user is the same person in every namespace.
     */
    @Bean
    @ConditionalOnMissingBean(UserPlugin.class)
    UserPlugin userPlugin() {
        return new UserPlugin();
    }

    /** The users as tables on the runtime's {@code Sql}. */
    @Bean
    PgUserPlugin pgUserPlugin() {
        return new PgUserPlugin();
    }

    /**
     * The accounts users attached and the OAuth apps they connect through, installed into the runtime.
     * Installation-wide like the users, and encrypted like their variables.
     */
    @Bean
    @ConditionalOnMissingBean(CredentialsPlugin.class)
    CredentialsPlugin credentialsPlugin() {
        return new CredentialsPlugin();
    }

    /** The credentials as tables on the runtime's {@code Sql}. */
    @Bean
    PgCredentialsPlugin pgCredentialsPlugin() {
        return new PgCredentialsPlugin();
    }

    /** How stored credentials stand in JSON, for every mapper of the runtime: the stores read connections with it. */
    @Bean
    @ConditionalOnMissingBean(CredentialsJsonPlugin.class)
    CredentialsJsonPlugin credentialsJsonPlugin() {
        return new CredentialsJsonPlugin();
    }

    // ── MCP gateway ─────────────────────────────────────────────────────────

    /**
     * The in-process MCP gateway's registrations ({@code mc_mcp_server}) and
     * discovery cache ({@code mc_mcp_schema_cache}), per namespace. A
     * namespace's registration files under {@code <mindconnect.data.base-dir>}
     * are imported the first time it is used, and kept. Without this bean the
     * gateway keeps both in files.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "ai.mindconnect.mcp.gateway.adapter.pg.PgMcpStoreFactory")
    @ConditionalOnProperty(prefix = "mindconnect.mcp", name = "enabled", havingValue = "true", matchIfMissing = true)
    static class Mcp {
        @Bean
        @ConditionalOnMissingBean(ai.mindconnect.mcp.gateway.port.out.McpStoreFactory.class)
        ai.mindconnect.mcp.gateway.port.out.McpStoreFactory mcpStoreFactory(
                Sql mindconnectSql, @Value("${mindconnect.data.base-dir:data}") String baseDir,
                JsonMapperFactory json) {
            java.nio.file.Path dataDir = java.nio.file.Path.of(baseDir);
            return new ai.mindconnect.mcp.gateway.adapter.pg.PgMcpStoreFactory(mindconnectSql, dataDir,
                    new ai.mindconnect.mcp.gateway.local.adapter.file.FileMcpStoreFactory(dataDir, json), json);
        }
    }

    /** The runtime's users, for the application's own beans. */
    static final class Exports extends RegistryExportRegistrar {

        @Override
        protected List<RegistryExport> exports(Environment environment) {
            return List.of(
                    RegistryExport.of("userRepository", UserRepository.class),
                    RegistryExport.of("apiTokenRepository", ApiTokenRepository.class),
                    RegistryExport.of("userToolRepository", UserToolRepository.class),
                    RegistryExport.of("notificationRepository", NotificationRepository.class),
                    RegistryExport.of("preferenceRepository", PreferenceRepository.class),
                    RegistryExport.of("userService", UserService.class),
                    // The zone each user lives in, for the profile page as for the runtime's prompt and tools.
                    RegistryExport.of("timeZones", TimeZones.class),
                    RegistryExport.of("connectionRepository", ConnectionRepository.class),
                    RegistryExport.of("oAuthProviderRepository", OAuthProviderRepository.class),
                    // What each user's screens remember; a service without a port.
                    RegistryExport.of("preferenceService", PreferenceService.class).unlessPresent(),
                    // The OAuth flow the screens drive, and the app registrations the class path brought.
                    RegistryExport.of("oAuthProviderContributions", OAuthProviderContributions.class).unlessPresent(),
                    RegistryExport.of("oAuthFlow", OAuthFlow.class).unlessPresent(),
                    RegistryExport.of("oAuthConnections", OAuthConnections.class).unlessPresent());
        }
    }
}
