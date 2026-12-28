package ai.mindconnect.mcp.export.admin.ui;

import java.util.List;

import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;
import ai.mindconnect.ui.model.UiAction;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;

/** MCP exports admin UI: the exports of the namespace, each with its address and how many tools it offers. */
final class McpExportListPage {

    static final String BASE = "/mcp-exports";

    /** Where an export is served, below the address of the installation. */
    static final String ENDPOINT = "/api/mcp/";

    private final List<McpExportDefinition> exports;

    McpExportListPage(List<McpExportDefinition> exports) {
        this.exports = exports;
    }

    UiPage render() {
        UiList list = UiList.of("mcp-export-list", "MCP Exports")
                .icon("plug")
                .action(UiAction.primary("create", "New MCP Export").icon("add")
                        .onClick(McpExportRoutes.newExport()));
        if (exports.isEmpty()) {
            list.item(UiList.Item.of("empty", "No exports yet")
                    .description("An export serves tools of this namespace to an MCP client."));
        }
        for (McpExportDefinition export : exports) {
            list.item(UiList.Item.of(export.name(), export.name())
                    .description(addressToolsAndWorkspace(export))
                    .href(BASE + "/" + export.name())
                    .action(UiAction.danger("delete", "Delete").icon("delete")
                            .confirm("Delete MCP export '" + export.name() + "'? Clients connected to it lose its tools.")
                            .onClick(McpExportRoutes.delete(export.name()))));
        }
        return UiPage.of(BASE, list);
    }

    private static String addressToolsAndWorkspace(McpExportDefinition export) {
        String text = ENDPOINT + export.name() + " · " + export.tools().size() + " tool(s)";
        return export.workspace() == McpExportWorkspace.NONE ? text
                : text + " · workspace " + workspaceLabel(export.workspace());
    }

    static String workspaceLabel(McpExportWorkspace workspace) {
        return switch (workspace) {
            case NONE -> "none";
            case PER_USER -> "per user";
            case SHARED -> "shared";
        };
    }
}
