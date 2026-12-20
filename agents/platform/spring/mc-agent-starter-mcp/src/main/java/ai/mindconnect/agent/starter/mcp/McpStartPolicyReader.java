package ai.mindconnect.agent.starter.mcp;

import org.springframework.core.env.Environment;

import ai.mindconnect.agent.starter.session.setting.PropertySetting;
import ai.mindconnect.mcp.gateway.plugin.McpGatewayPlugin;
import ai.mindconnect.mcp.gateway.service.McpStartPolicy;

/**
 * Reads which kinds of MCP server start on this machine from the properties, through
 * {@link McpGatewayPlugin}'s own settings, so the Spring apps and a plugin host decide alike: off unless set.
 */
final class McpStartPolicyReader {

    private McpStartPolicyReader() {
    }

    static McpStartPolicy read(Environment environment) {
        return new McpStartPolicy(PropertySetting.read(environment, McpGatewayPlugin.ALLOW_PROCESS),
                PropertySetting.read(environment, McpGatewayPlugin.ALLOW_DOCKER));
    }
}
