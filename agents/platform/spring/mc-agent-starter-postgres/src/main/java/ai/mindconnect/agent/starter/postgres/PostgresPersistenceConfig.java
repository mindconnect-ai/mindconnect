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
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingSource;
import java.util.Optional;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.agent.starter.postgres.pg.PostgresExports;
import ai.mindconnect.agent.starter.postgres.pg.PostgresPersistence;
import java.util.List;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Import;
import ai.mindconnect.agent.tool.port.out.UserTimeZone;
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
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.AutoConfiguration;

import javax.sql.DataSource;

/**
 * Every repository port on Postgres, switched on by
 * {@code mindconnect.persistence.kind=postgres} (formerly {@code mindconnect.persistence}). The file
 * stores carry the matching {@code file} condition, so exactly one set of beans exists.
 *
 * <p>One pooled {@link DataSource}; the runtime builds the one {@link Sql}
 * around its mapper from it, so a document in the database is the same JSON
 * the file store would have written. Every store creates its own tables on
 * start (no migration tool).
 *
 * <pre>
 * mindconnect:
 *   persistence:
 *     kind: postgres
 *   datasource:            # formerly postgres
 *     url: jdbc:postgresql://localhost:5432/mindconnect
 *     username: mindconnect
 *     password: …
 * </pre>
 */
@AutoConfiguration
@ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'postgres'")
@Import({PostgresPersistenceConfig.Exports.class, PostgresExports.class})
public class PostgresPersistenceConfig {

    private static final Logger log = LoggerFactory.getLogger(PostgresPersistenceConfig.class);

    @Bean(destroyMethod = "close")
    DataSource mindconnectDataSource(@Value("${mindconnect.datasource.url:${mindconnect.postgres.url}}") String url,
                                     @Value("${mindconnect.datasource.username:${mindconnect.postgres.username:}}") String username,
                                     @Value("${mindconnect.datasource.password:${mindconnect.postgres.password:}}") String password,
                                     @Value("${mindconnect.datasource.pool-size:${mindconnect.postgres.pool-size:10}}") int poolSize) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        if (!username.isBlank()) config.setUsername(username);
        if (!password.isBlank()) config.setPassword(password);
        config.setMaximumPoolSize(poolSize);
        config.setPoolName("mindconnect");
        log.info("Persistence: postgres at {}", url.replaceAll("password=[^&]*", "password=***"));
        return new HikariDataSource(config);
    }

    /** The turns' task queue in the database, where {@code mindconnect.task-queue.persistence=postgres}. */
    @Bean
    @Conditional(TaskQueueInPostgres.class)
    Plugin postgresTaskQueue(Environment environment) {
        return PostgresPersistence.taskQueue(environment);
    }

    /** Whether the task queue is in the database, read as the runtime reads {@link InstallationSetting#TASK_QUEUE_PERSISTENCE}. */
    static final class TaskQueueInPostgres implements Condition {

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            PluginRegistry registry = new DefaultPluginRegistry();
            registry.provide(SettingSource.class,
                    () -> key -> Optional.ofNullable(context.getEnvironment().getProperty("mindconnect." + key)));
            return InstallationSetting.POSTGRES.equals(registry.setting(InstallationSetting.TASK_QUEUE_PERSISTENCE));
        }
    }

    /** The {@code Sql} and the data sources the stores in Postgres work on; the stores choose themselves. */
    @Bean
    Plugin postgresDatabase() {
        return PostgresPersistence.database();
    }

    /** The default data source is {@link #mindconnectDataSource}; a named one is a pool of its own. */
    @Bean
    Plugin postgresDataSources() {
        return PostgresPersistence.dataSources();
    }

    /**
     * The users, their API tokens, tools, notices and preferences, installed into the
     * runtime: the runtime asks a user's zone and own variables, so it holds the stores.
     * Installation-wide, not per namespace: a user is the same person in every namespace.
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

    /**
     * The in-process MCP gateway's registrations and discovery cache, per namespace.
     * A namespace's registration files are imported the first time it is used, and kept.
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
                    new ai.mindconnect.mcp.gateway.adapter.file.FileMcpStoreFactory(dataDir, json), json);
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
                    RegistryExport.of("timeZones", UserTimeZone.class),
                    RegistryExport.of("connectionRepository", ConnectionRepository.class),
                    RegistryExport.of("oAuthProviderRepository", OAuthProviderRepository.class),
                    // What each user's screens remember; a service without a port.
                    RegistryExport.of("preferenceService", PreferenceService.class).unlessPresent(),
                    RegistryExport.of("oAuthProviderContributions", OAuthProviderContributions.class).unlessPresent(),
                    RegistryExport.of("oAuthFlow", OAuthFlow.class).unlessPresent(),
                    RegistryExport.of("oAuthConnections", OAuthConnections.class).unlessPresent());
        }
    }
}
