package ai.mindconnect.agent.quarkus.mcp.export;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Singleton;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.mcp.export.adapter.jsonrpc.McpExportJsonRpcAdapter;
import ai.mindconnect.mcp.export.admin.ui.McpExportAdminContributionFactory;
import ai.mindconnect.mcp.export.plugin.McpExportPlugin;
import ai.mindconnect.mcp.export.port.in.McpExportService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Makes the runtime serve MCP exports: the plugin that adds them to it, the protocol in front of
 * its service, and the screen of the exports with its menu entry for the admin UI.
 */
@Singleton
public class McpExportProducer {

    @Produces
    @Singleton
    Plugin mcpExportPlugin() {
        return new McpExportPlugin();
    }

    /** Asks the runtime for the service at each message: nothing is looked up before the first call. */
    @Produces
    @Singleton
    McpExportJsonRpcAdapter mcpExportJsonRpcAdapter(PluginRegistry registry) {
        return new McpExportJsonRpcAdapter(() -> registry.get(McpExportService.class));
    }

    @Produces
    @Singleton
    AdminEndpointContribution mcpExportScreen(PluginRegistry registry) {
        return McpExportAdminContributionFactory.screen(registry);
    }

    @Produces
    @Singleton
    AdminMenuContribution mcpExportMenu(PluginRegistry registry) {
        return McpExportAdminContributionFactory.menu(registry);
    }
}
