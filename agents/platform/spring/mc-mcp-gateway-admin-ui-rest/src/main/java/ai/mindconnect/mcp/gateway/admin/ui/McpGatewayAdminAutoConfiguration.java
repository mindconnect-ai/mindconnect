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
 * MCP gateway admin UI: adds the MCP gateway screen to a host that has both gateway ports to
 * administer, and the access dialog where the host serves one.
 */
@AutoConfiguration
@AutoConfigureAfter(name = McpGatewayAdminAutoConfiguration.IN_PROCESS_GATEWAY_CONFIGURATION_NAMED_NOT_DEPENDED_ON)
public class McpGatewayAdminAutoConfiguration {

    static final String IN_PROCESS_GATEWAY_CONFIGURATION_NAMED_NOT_DEPENDED_ON =
            "ai.mindconnect.agent.starter.mcp.McpGatewayAutoConfiguration";

    @Bean
    @ConditionalOnBean({McpRegistryAdmin.class, McpGateway.class})
    @ConditionalOnMissingBean
    public McpGatewayUiService mcpGatewayUiService(McpRegistryAdmin admin, McpGateway gateway,
                                                         ObjectProvider<McpCatalog> catalogIfOffered,
                                                         JsonMapperFactory json,
                                                         ObjectProvider<McpServerAccessDialog> accessDialogIfServed) {
        return new McpGatewayUiService(admin, gateway, catalogIfOffered.getIfAvailable(), json,
                accessDialogIfServed.getIfAvailable());
    }
}
