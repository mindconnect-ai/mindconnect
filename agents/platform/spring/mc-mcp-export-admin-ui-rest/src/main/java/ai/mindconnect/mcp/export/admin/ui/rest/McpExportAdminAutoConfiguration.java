package ai.mindconnect.mcp.export.admin.ui.rest;

import java.util.List;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.mcp.export.admin.ui.McpExportUiService;
import ai.mindconnect.mcp.export.port.in.McpExportAdmin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * MCP exports admin UI: adds the screen of the exports to the admin UI of a host whose runtime
 * serves them, and its entry to the tools of the menu for who shapes the namespace.
 */
@AutoConfiguration
public class McpExportAdminAutoConfiguration {

    /** The group of the admin menu the entry joins: groups of one id merge. */
    static final String TOOLS_GROUP = "nav-group-tools";

    @Bean
    AdminEndpointContribution mcpExportScreen(PluginRegistry registry) {
        return runtime -> registry.find(McpExportAdmin.class)
                .<List<Object>>map(admin -> List.of(new McpExportUiService(admin,
                        () -> registry.get(ToolRegistry.class).toolNames())))
                .orElse(List.of());
    }

    @Bean
    AdminMenuContribution mcpExportMenu(PluginRegistry registry) {
        return admin -> admin && registry.find(McpExportAdmin.class).isPresent()
                ? List.of(AdminMenuContribution.Entry.group(TOOLS_GROUP, "Tools", "tools", List.of(
                        AdminMenuContribution.Entry.of("nav-mcp-exports", "MCP Exports", "/mcp-exports", "plug"))))
                : List.of();
    }
}
