package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.mcp.gateway.local.service.LocalMcpGateway;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/**
 * A deleted namespace is forgotten by the in-process MCP gateway. The gateway
 * is a tool and knows no namespaces of the installation, and the namespaces
 * know no tools; this starter knows both, so the purge is contributed here.
 *
 * <p>Ordered after the gateway's own auto-configuration and guarded like it:
 * {@code @ConditionalOnBean} only sees the beans registered before it, and
 * the purge belongs to an enabled, present gateway only.
 */
@AutoConfiguration(afterName = "ai.mindconnect.mcp.gateway.local.config.McpGatewayAutoConfiguration")
@ConditionalOnClass(name = "ai.mindconnect.mcp.gateway.local.service.LocalMcpGateway")
@ConditionalOnProperty(prefix = "mindconnect.mcp", name = "enabled", havingValue = "true", matchIfMissing = true)
public class McpGatewayPurgeAutoConfiguration {

    /** Its registrations went with the namespace's directory or rows; what the gateway holds in memory goes here. */
    @Bean
    @ConditionalOnBean(LocalMcpGateway.class)
    NamespacePurge mcpGatewayPurge(LocalMcpGateway gateway) {
        return gateway::forget;
    }
}
