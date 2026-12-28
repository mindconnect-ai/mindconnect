package ai.mindconnect.mcp.export.plugin;

import java.util.List;

import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.mcp.export.adapter.memory.InMemoryMcpExportRepository;
import ai.mindconnect.mcp.export.port.in.McpExportAdmin;
import ai.mindconnect.mcp.export.port.in.McpExportService;
import ai.mindconnect.mcp.export.port.out.McpExportRepository;
import ai.mindconnect.mcp.export.service.LocalMcpExportAdmin;
import ai.mindconnect.mcp.export.service.LocalMcpExportService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Tools served over MCP in a plugin host: the {@link McpExportService} an endpoint asks, over the
 * host's tool registry, its permission rules and its hooks of every tool call, and the
 * {@link McpExportAdmin} a screen changes the exports through. The exports are kept
 * in memory where nobody provides a {@link McpExportRepository}.
 */
public final class McpExportPlugin implements Plugin {

    @Override
    public String name() {
        return "mcp-export";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(McpExportRepository.class, () -> new InMemoryMcpExportRepository(List.of()));
        registry.provide(McpExportService.class, () -> LocalMcpExportService.in(registry));
        registry.provide(McpExportAdmin.class, () -> new LocalMcpExportAdmin(registry.get(McpExportRepository.class),
                () -> registry.find(AccessGuard.class), () -> registry.get(ToolRegistry.class)));
    }
}
