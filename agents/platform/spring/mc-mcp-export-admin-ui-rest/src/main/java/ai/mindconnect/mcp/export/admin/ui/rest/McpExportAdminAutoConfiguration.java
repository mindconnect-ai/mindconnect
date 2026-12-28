package ai.mindconnect.mcp.export.admin.ui.rest;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.mcp.export.admin.ui.McpExportAdminContributionFactory;
import ai.mindconnect.plugin.PluginRegistry;

/** MCP exports admin UI: the screen of the exports and its menu entry as beans of a Spring host. */
@AutoConfiguration
public class McpExportAdminAutoConfiguration {

    @Bean
    AdminEndpointContribution mcpExportScreen(PluginRegistry registry) {
        return McpExportAdminContributionFactory.screen(registry);
    }

    @Bean
    AdminMenuContribution mcpExportMenu(PluginRegistry registry) {
        return McpExportAdminContributionFactory.menu(registry);
    }
}
