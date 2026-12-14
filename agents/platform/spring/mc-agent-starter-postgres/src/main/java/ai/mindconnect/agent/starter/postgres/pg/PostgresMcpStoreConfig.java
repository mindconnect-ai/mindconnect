package ai.mindconnect.agent.starter.postgres.pg;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.mcp.gateway.adapter.file.FileMcpStoreFactory;
import ai.mindconnect.mcp.gateway.adapter.pg.PgMcpStoreFactory;
import ai.mindconnect.mcp.gateway.port.out.McpStoreFactory;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The in-process MCP gateway's registrations and discovery cache, per namespace, in the runtime's database.
 * A namespace's registration files are imported the first time it is used, and kept. Imported by
 * {@code PostgresPersistenceConfig}, which applies only under Postgres persistence.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(name = "ai.mindconnect.mcp.gateway.adapter.pg.PgMcpStoreFactory")
@ConditionalOnProperty(prefix = "mindconnect.mcp", name = "enabled", havingValue = "true", matchIfMissing = true)
public class PostgresMcpStoreConfig {

    @Bean
    @ConditionalOnMissingBean(McpStoreFactory.class)
    McpStoreFactory mcpStoreFactory(PluginRegistry registry, @Value("${mindconnect.data.base-dir:data}") String baseDir,
                                    JsonMapperFactory json) {
        Path dataDir = Path.of(baseDir);
        return new PgMcpStoreFactory(registry.get(Sql.class), dataDir, new FileMcpStoreFactory(dataDir, json), json);
    }
}
