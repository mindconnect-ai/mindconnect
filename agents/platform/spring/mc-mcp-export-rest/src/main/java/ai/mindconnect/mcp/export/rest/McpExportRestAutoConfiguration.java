package ai.mindconnect.mcp.export.rest;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import ai.mindconnect.mcp.export.adapter.jsonrpc.McpExportJsonRpcAdapter;
import ai.mindconnect.mcp.export.plugin.McpExportPlugin;
import ai.mindconnect.mcp.export.port.in.McpExportService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Serves the runtime's MCP exports when this module is on the classpath: the plugin that makes the
 * exports a service of the runtime, and the endpoint in front of it.
 */
@AutoConfiguration
@ConditionalOnWebApplication
@Import(McpExportController.class)
public class McpExportRestAutoConfiguration {

    @Bean
    Plugin mcpExportPlugin() {
        return new McpExportPlugin();
    }

    /** Asks the runtime for the service at each message: the registry starts after the beans are made. */
    @Bean
    McpExportJsonRpcAdapter mcpExportJsonRpcAdapter(PluginRegistry registry) {
        return new McpExportJsonRpcAdapter(() -> registry.get(McpExportService.class));
    }
}
