package ai.mindconnect.agent.starter.postgres;

import ai.mindconnect.agent.starter.session.setting.ConditionalOnPersistence;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.agent.starter.session.export.RuntimeExports;
import ai.mindconnect.agent.starter.postgres.pg.PostgresExports;
import org.springframework.context.annotation.Import;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.AutoConfiguration;

import javax.sql.DataSource;

/**
 * The application side of Postgres persistence, switched on by
 * {@code mindconnect.persistence.kind=postgres} (formerly {@code mindconnect.persistence}). The stores
 * in Postgres are on the class path through this starter and choose themselves in the runtime.
 *
 * <p>One pooled {@link DataSource}, the runtime's — a {@code DataSource} bean of the application's own
 * takes its place — handed to the application as the bean {@code mindconnectDataSource}; the runtime
 * builds the one {@link Sql} around its mapper from it, so a document in the database is the same JSON
 * the file store would have written. Every store creates its own tables on start (no migration tool).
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
@ConditionalOnPersistence(Persistence.POSTGRES)
@Import({RuntimeExports.Users.class, PostgresExports.class})
public class PostgresPersistenceConfig {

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
}
