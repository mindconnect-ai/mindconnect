package ai.mindconnect.agent.starter.mcp;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.starter.session.SpringServiceBeanPlugin;
import ai.mindconnect.mcp.gateway.port.in.McpCatalog;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.Plugin;

/**
 * The gateway, its administration and its catalog as services of the runtime, for the MCP tools and the screens that offer
 * them: the in-process ones of {@link McpGatewayAutoConfiguration}, or the host's own gateway. After it, as
 * {@code @ConditionalOnBean} sees only the beans registered before.
 */
@AutoConfiguration(after = McpGatewayAutoConfiguration.class)
public class McpGatewayRuntimeServiceAutoConfiguration {

    @Bean
    @ConditionalOnBean(McpGateway.class)
    Plugin mcpGatewayService(ApplicationContext context) {
        return new SpringServiceBeanPlugin("mcp-gateway-service", context, McpGateway.class);
    }

    @Bean
    @ConditionalOnBean(McpRegistryAdmin.class)
    Plugin mcpRegistryAdminService(ApplicationContext context) {
        return new SpringServiceBeanPlugin("mcp-registry-admin-service", context, McpRegistryAdmin.class);
    }

    @Bean
    @ConditionalOnBean(McpCatalog.class)
    Plugin mcpCatalogService(ApplicationContext context) {
        return new SpringServiceBeanPlugin("mcp-catalog-service", context, McpCatalog.class);
    }
}
