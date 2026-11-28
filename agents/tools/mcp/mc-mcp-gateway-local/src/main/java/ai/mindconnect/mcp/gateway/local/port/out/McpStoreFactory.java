package ai.mindconnect.mcp.gateway.local.port.out;

import ai.mindconnect.agent.scope.ScopeSupplier;

/**
 * Where the gateway keeps its registrations and its discovery cache, in the
 * namespace the scope names per call. Files by default; the Postgres starter
 * contributes the tables under {@code mindconnect.persistence=postgres}
 * ({@code FileMcpStoreFactory} for the files).
 */
public interface McpStoreFactory {

    /** The registrations of the namespace {@code scope} names per call. */
    McpServerRepository serverRepository(ScopeSupplier scope);

    /** The discovery cache of the namespace {@code scope} names per call. */
    McpDiscoveryStore discoveryStore(ScopeSupplier scope);
}
