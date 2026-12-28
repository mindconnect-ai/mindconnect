package ai.mindconnect.mcp.export.admin.ui;

import java.util.List;

import ai.mindconnect.agent.admin.ui.AdminEndpointContribution;
import ai.mindconnect.agent.admin.ui.shell.AdminMenuContribution;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.mcp.export.port.in.McpExportAdmin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * What adds the screen of the MCP exports to the admin UI of a host whose runtime serves them: the
 * same for every host, which only makes the two its beans.
 */
public final class McpExportAdminContributionFactory {

    /** The group of the admin menu the entry joins: groups of one id merge. */
    private static final String TOOLS_GROUP = "nav-group-tools";

    private McpExportAdminContributionFactory() {
    }

    public static AdminEndpointContribution screen(PluginRegistry registry) {
        return runtime -> registry.find(McpExportAdmin.class)
                .<List<Object>>map(admin -> List.of(new McpExportUiService(admin,
                        () -> registry.get(ToolRegistry.class).toolNames())))
                .orElse(List.of());
    }

    /** The entry among the tools, for who shapes the namespace. */
    public static AdminMenuContribution menu(PluginRegistry registry) {
        return admin -> admin && registry.find(McpExportAdmin.class).isPresent()
                ? List.of(AdminMenuContribution.Entry.group(TOOLS_GROUP, "Tools", "tools", List.of(
                        AdminMenuContribution.Entry.of("nav-mcp-exports", "MCP Exports", McpExportListPage.BASE, "plug"))))
                : List.of();
    }
}
