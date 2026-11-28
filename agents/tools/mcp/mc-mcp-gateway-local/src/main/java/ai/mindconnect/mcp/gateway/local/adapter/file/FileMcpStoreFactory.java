package ai.mindconnect.mcp.gateway.local.adapter.file;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.mcp.gateway.local.port.out.McpDiscoveryStore;
import ai.mindconnect.mcp.gateway.local.port.out.McpServerRepository;
import ai.mindconnect.mcp.gateway.local.port.out.McpStoreFactory;

import java.nio.file.Path;

/**
 * Both stores as files under {@code <storageRoot>/<namespace>/system} —
 * {@code mcp-servers} and {@code mcp-schema-cache}.
 */
public final class FileMcpStoreFactory implements McpStoreFactory {

    private final Path storageRoot;
    private final JsonMapperFactory json;

    public FileMcpStoreFactory(Path storageRoot, JsonMapperFactory json) {
        this.storageRoot = storageRoot;
        this.json = json;
    }

    @Override
    public McpServerRepository serverRepository(ScopeSupplier scope) {
        return new FileMcpServerRepository(storageRoot, scope, json);
    }

    @Override
    public McpDiscoveryStore discoveryStore(ScopeSupplier scope) {
        return new FileMcpDiscoveryStore(storageRoot, scope, json);
    }
}
