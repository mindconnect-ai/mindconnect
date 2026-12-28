package ai.mindconnect.mcp.export.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.tool.service.ToolPathConfinement;
import ai.mindconnect.mcp.export.domain.McpExportDefinition;
import ai.mindconnect.mcp.export.domain.McpExportWorkspace;

/**
 * What an export makes of a tool it names, because a call over MCP has no session behind it. A tool
 * that works in a directory is not served by an export without a workspace: it would work in the
 * directory every caller of every export shares. A command runs in the foreground only: nobody
 * comes back for a process left running.
 */
final class McpExportToolPolicy {

    /** The parameters an export fixes, by tool: {@code bash} starts nothing in the background. */
    private static final Map<String, Map<String, Object>> FIXED_PARAMETERS =
            Map.of("bash", Map.of("background", false));

    private final Supplier<ToolRegistry> tools;

    /** @param tools the runtime's tools, asked at each call */
    McpExportToolPolicy(Supplier<ToolRegistry> tools) {
        this.tools = tools;
    }

    /** The names of the export's tools that need a workspace it does not have. */
    List<String> withoutWorkspace(McpExportDefinition export) {
        return export.tools().stream().filter(binding -> served(export, binding).isEmpty())
                .map(ToolBinding::name).toList();
    }

    /** The binding as the export serves it; empty for a tool it does not serve. */
    Optional<ToolBinding> served(McpExportDefinition export, ToolBinding binding) {
        if (export.workspace() == McpExportWorkspace.NONE && worksInDirectory(binding.toolName())) {
            return Optional.empty();
        }
        Map<String, Object> fixed = FIXED_PARAMETERS.get(binding.toolName());
        if (fixed == null) {
            return Optional.of(binding);
        }
        Map<String, Object> merged = new LinkedHashMap<>(binding.fixedParameters());
        merged.putAll(fixed);
        return Optional.of(binding.withFixedParameters(merged));
    }

    /** A tool that can be rooted in a directory of the host says so by the path override it takes. */
    private boolean worksInDirectory(String toolName) {
        return tools.get().overridesSchema(toolName)
                .map(schema -> schema.toMap().get("properties"))
                .filter(Map.class::isInstance)
                .map(properties -> ToolPathConfinement.PATH_OVERRIDES.stream().anyMatch(((Map<?, ?>) properties)::containsKey))
                .orElse(false);
    }
}
