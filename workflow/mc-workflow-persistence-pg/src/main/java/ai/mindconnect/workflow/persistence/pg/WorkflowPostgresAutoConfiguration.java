package ai.mindconnect.workflow.persistence.pg;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.port.WorkflowDataRepository;
import ai.mindconnect.workflow.persistence.port.WorkflowInstanceRepository;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.nio.file.Path;

/**
 * Workflow definitions and suspended instances in Postgres, switched on by
 * {@code mindconnect.persistence.kind=postgres} — the same switch the agent
 * runtime uses, so one setting moves an application as a whole.
 *
 * <p>Uses the application's {@link DataSource} when there is one and opens its own pool from {@code mindconnect.datasource.*} (formerly {@code mindconnect.postgres.*})
 * otherwise, so the standalone workflow admin app needs nothing more than
 * the properties.
 *
 * <p>A host with a {@link PluginRegistry}, such as the agent apps, keeps its workflows there, in
 * Postgres through {@link PgWorkflowRepositoryPlugin}: nothing here then.
 */
// After the agent runtime, whose registry it looks for; harmless when it is absent.
@AutoConfiguration(afterName = "ai.mindconnect.agent.starter.session.SessionAutoConfiguration")
@ConditionalOnExpression("'${mindconnect.persistence.kind:${mindconnect.persistence:file}}' == 'postgres'")
@ConditionalOnMissingBean(PluginRegistry.class)
public class WorkflowPostgresAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(WorkflowPostgresAutoConfiguration.class);

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(DataSource.class)
    DataSource mindconnectDataSource(Environment environment) {
        String url = property(environment, "url", null);
        if (url == null) {
            throw new IllegalStateException("mindconnect.persistence.kind=postgres needs mindconnect.datasource.url");
        }
        String username = property(environment, "username", "");
        String password = property(environment, "password", "");
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        if (!username.isBlank()) config.setUsername(username);
        if (!password.isBlank()) config.setPassword(password);
        config.setMaximumPoolSize(Integer.parseInt(property(environment, "pool-size", "10")));
        config.setPoolName("mindconnect");
        log.info("Workflow persistence: postgres at {}", url.replaceAll("password=[^&]*", "password=***"));
        return new HikariDataSource(config);
    }

    /** {@code mindconnect.datasource.<name>}, else the former {@code mindconnect.postgres.<name>} with a warning. */
    private static String property(Environment environment, String name, String otherwise) {
        String current = environment.getProperty("mindconnect.datasource." + name);
        if (current != null) {
            return current;
        }
        String former = environment.getProperty("mindconnect.postgres." + name);
        if (former != null) {
            log.warn("Setting postgres.{} is set under the key it had before; use datasource.{}", name, name);
            return former;
        }
        return otherwise;
    }

    /**
     * Backs off when the host brings its own. What the file store kept under {@code mindconnect.data.base-dir}
     * is imported once.
     */
    @Bean
    @ConditionalOnMissingBean(WorkflowDataRepository.class)
    WorkflowDataRepository workflowDataRepository(DataSource dataSource,
                                                  @Value("${mindconnect.namespace:local}") String partition,
                                                  @Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                  JsonMapperFactory json) {
        return new PgWorkflowRepositoryFactory(Sql.of(dataSource), () -> partition, Path.of(baseDir), json)
                .workflowDataRepository();
    }

    @Bean
    @ConditionalOnMissingBean(WorkflowInstanceRepository.class)
    WorkflowInstanceRepository workflowInstanceRepository(DataSource dataSource,
                                                          @Value("${mindconnect.namespace:local}") String partition,
                                                          @Value("${mindconnect.data.base-dir:data}") String baseDir,
                                                          JsonMapperFactory json) {
        return new PgWorkflowRepositoryFactory(Sql.of(dataSource), () -> partition, Path.of(baseDir), json)
                .workflowInstanceRepository();
    }
}
