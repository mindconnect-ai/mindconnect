package ai.mindconnect.agent.api.service.mcp;

import java.util.List;
import java.util.Optional;

import ai.mindconnect.agent.api.service.NotConfiguredException;
import ai.mindconnect.agent.api.service.auth.RequestRefusedException;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.mcp.gateway.domain.McpDiscovery;
import ai.mindconnect.mcp.gateway.domain.McpServerId;
import ai.mindconnect.mcp.gateway.domain.McpServerRegistration;
import ai.mindconnect.mcp.gateway.port.in.McpCatalog;
import ai.mindconnect.mcp.gateway.port.in.McpGateway;
import ai.mindconnect.mcp.gateway.port.in.McpRegistryAdmin;

/**
 * The MCP servers registered in the caller's namespace: listed, probed before they are stored, registered,
 * changed and removed, with the tools each one offers, and the public catalog a server can be taken from. The
 * gateway's administration decides who may; a secret of a server's target is answered masked.
 */
public final class McpServerApiService {

    private static final int CATALOG_LIMIT = 40;

    private final ManagementRuntime runtime;

    public McpServerApiService(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    public List<McpServerView> getServers() {
        return admin().all().stream().map(this::view).toList();
    }

    public McpServerView getServer(String id) {
        return view(stored(id));
    }

    /** Registers the server under {@code id}, or replaces the one that is there. */
    public McpServerView save(String id, McpServerView server) {
        admin().save(registration(id, server));
        return getServer(id);
    }

    public void delete(String id) {
        admin().delete(stored(id).id());
    }

    /** Connects to the server as {@code server} describes it, without storing anything. */
    public McpProbeView probe(String id, McpServerView server) {
        return McpProbeView.of(admin().probe(registration(id, server)));
    }

    public McpDiscovery getTools(String id) {
        return admin().discovery(stored(id).id());
    }

    /** Asks the server for its tools anew. */
    public McpDiscovery refreshTools(String id) {
        McpServerId server = stored(id).id();
        admin().refresh(server);
        return admin().discovery(server);
    }

    public List<McpCatalogEntryView> searchCatalog(String query) {
        McpCatalog catalog = runtime.find(McpCatalog.class)
                .orElseThrow(() -> new NotConfiguredException("An MCP catalog"));
        return catalog.search(query, CATALOG_LIMIT).stream().map(McpCatalogEntryView::of).toList();
    }

    private McpServerView view(McpServerRegistration registration) {
        return McpServerView.of(registration, runtime.find(McpGateway.class)
                .map(gateway -> gateway.tools(registration.id()).size()).orElse(null));
    }

    private McpServerRegistration registration(String id, McpServerView server) {
        McpServerId serverId = McpServerId.of(id);
        Optional<McpServerRegistration> stored = admin().findById(serverId);
        String prefix = stored.map(McpServerRegistration::toolNamePrefix).orElse(server.toolNamePrefix());
        if (server.toolNamePrefix() != null && !server.toolNamePrefix().equals(prefix)) {
            throw new IllegalArgumentException("The tool name prefix is fixed once a server is registered, since "
                    + "agents bind the tool names it makes. It stays '" + prefix + "'");
        }
        if (server.target() == null) {
            throw new IllegalArgumentException("A server needs a target");
        }
        return new McpServerRegistration(serverId, server.displayName(), server.description(),
                server.enabled() == null || server.enabled(), prefix,
                server.target().toTarget(stored.map(McpServerRegistration::target).orElse(null)), null);
    }

    private McpServerRegistration stored(String id) {
        return admin().findById(McpServerId.of(id)).orElseThrow(() -> new RequestRefusedException(
                RequestRefusedException.Reason.NOT_FOUND, "No such MCP server: " + id));
    }

    private McpRegistryAdmin admin() {
        return runtime.find(McpRegistryAdmin.class).orElseThrow(() -> new NotConfiguredException("An MCP gateway"));
    }
}
