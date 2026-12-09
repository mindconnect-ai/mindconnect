package ai.mindconnect.mcp.gateway.port.in;

import java.util.List;

import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;

/**
 * A directory of MCP servers somebody else maintains — a place to look
 * before writing a registration by hand.
 *
 * <p>Entries are suggestions; only an operator's save through
 * {@link McpRegistryAdmin} registers one.
 */
public interface McpCatalog {

    /** Where these entries come from, for the UI to say so. */
    String name();

    /**
     * Entries matching {@code query} (name and description, case-insensitive;
     * blank returns the head of the catalog), at most {@code limit}.
     *
     * <p>Never throws for a catalog that is unreachable or malformed: an
     * empty list is a usable answer, an exception in a search field is not.
     */
    List<McpCatalogEntry> search(String query, int limit);
}
