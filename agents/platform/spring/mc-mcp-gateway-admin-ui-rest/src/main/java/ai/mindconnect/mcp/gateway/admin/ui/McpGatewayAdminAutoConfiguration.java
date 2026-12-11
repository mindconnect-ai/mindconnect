package ai.mindconnect.mcp.gateway.admin.ui;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.domain.McpServerAccessDialog;
import ai.mindconnect.mcp.gateway.port.in.McpCatalog;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/**
 * Adds the MCP gateway screen to a host application that has a gateway to
 * administer. Without both ports there is nothing to manage, and the screen
 * stays away rather than rendering an empty shell.
 *
 * <p>The ordering hint names the in-process gateway's configuration by string:
 * {@code @ConditionalOnBean} only sees what is registered before it, and this
 * module must not depend on any particular implementation. The rows offer
 * the access dialog where a host serves one and says so with a
 * {@link McpServerAccessDialog} bean.
 */
@AutoConfiguration
@AutoConfigureAfter(name = "ai.mindconnect.agent.starter.mcp.McpGatewayAutoConfiguration")
public class McpGatewayAdminAutoConfiguration {

    @Bean
    @ConditionalOnBean({McpRegistryAdmin.class, McpGateway.class})
    @ConditionalOnMissingBean
    public McpGatewayUiController mcpGatewayUiController(McpRegistryAdmin admin, McpGateway gateway,
                                                         ObjectProvider<McpCatalog> catalog,
                                                         JsonMapperFactory json,
                                                         ObjectProvider<McpServerAccessDialog> accessDialog) {
        return new McpGatewayUiController(admin, gateway, catalog.getIfAvailable(), json,
                accessDialog.getIfAvailable());
    }
}
