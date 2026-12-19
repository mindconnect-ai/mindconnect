package ai.mindconnect.agent.cli.mcp;

import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.domain.McpTool;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;
import ai.mindconnect.plugin.PluginRegistry;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * What {@code /mcp} shows: each registered MCP server, how it is reached, where it was registered
 * and the tools it offers, under the names the model sees. The servers are asked again, so what is
 * shown is true now; one that does not answer says why.
 */
public final class McpServerListRenderer {

    private static final String GREY = "\033[90m";
    private static final String RED = "\033[31m";
    private static final String RESET = "\033[0m";

    private final PluginRegistry registry;

    public McpServerListRenderer(PluginRegistry registry) {
        this.registry = registry;
    }

    public String render() {
        Optional<McpRegistryAdmin> found = registry.find(McpRegistryAdmin.class);
        if (found.isEmpty()) {
            return "[This runtime has no MCP gateway.]";
        }
        McpRegistryAdmin registryAdmin = found.get();
        List<McpServerRegistration> all = registryAdmin.all();
        if (all.isEmpty()) {
            return "[No MCP servers. Name them in mcp.json in the CLI's home, then start the CLI again.]";
        }
        StringBuilder out = new StringBuilder("MCP servers:");
        for (McpServerRegistration server : all) {
            out.append("\n  ").append(server.id().value())
                    .append(GREY).append("  ").append(server.target())
                    .append(McpServerFileReader.FROM_FILE.equals(server.description()) ? "  (mcp.json)" : "  (registered elsewhere)")
                    .append(server.enabled() ? "" : "  (switched off)").append(RESET);
            out.append("\n    ").append(tools(registryAdmin, server));
        }
        return out.toString();
    }

    private static String tools(McpRegistryAdmin registryAdmin, McpServerRegistration server) {
        McpDiscovery discovery;
        try {
            registryAdmin.refresh(server.id());
            discovery = registryAdmin.discovery(server.id());
        } catch (RuntimeException e) {
            return RED + "does not answer: " + e.getMessage() + RESET;
        }
        if (discovery.tools().isEmpty()) {
            return GREY + "no tools" + RESET;
        }
        return discovery.tools().stream().map(McpTool::name).map(name -> server.toolNamePrefix() + "_" + name)
                .collect(Collectors.joining(", "));
    }
}
