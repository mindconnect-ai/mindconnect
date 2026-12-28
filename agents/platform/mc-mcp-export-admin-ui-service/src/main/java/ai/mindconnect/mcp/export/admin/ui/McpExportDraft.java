package ai.mindconnect.mcp.export.admin.ui;

import java.util.List;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/**
 * The export form's content as entered, so a rejected form is shown again exactly as submitted.
 *
 * @param tools the names the picked tools are offered under
 */
record McpExportDraft(String name, String description, List<String> tools, String workspace) {

    static McpExportDraft empty() {
        return new McpExportDraft("", "", List.of(), McpExportWorkspace.NONE.name());
    }

    static McpExportDraft of(McpExportDefinition export) {
        return new McpExportDraft(export.name(), export.description(),
                export.tools().stream().map(ToolBinding::name).toList(), export.workspace().name());
    }

    /**
     * The export the draft describes. A tool the stored export already binds keeps that binding, so
     * what a file gave it beyond the name is not lost by saving the form.
     *
     * @throws IllegalArgumentException for a name or a workspace no export can have
     */
    McpExportDefinition toExport(List<ToolBinding> storedBindings) {
        List<ToolBinding> bindings = tools.stream()
                .map(tool -> storedBindings.stream().filter(stored -> stored.name().equals(tool)).findFirst()
                        .orElseGet(() -> ToolBinding.of(tool)))
                .toList();
        return new McpExportDefinition(name, description, bindings, McpExportWorkspace.valueOf(workspace));
    }
}
