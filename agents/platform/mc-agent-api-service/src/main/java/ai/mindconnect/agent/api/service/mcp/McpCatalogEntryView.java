package ai.mindconnect.agent.api.service.mcp;

import java.util.List;

import ai.mindconnect.mcp.gateway.domain.McpCatalogEntry;
import ai.mindconnect.mcp.gateway.domain.McpToolNamePrefix;

/**
 * A server a public catalog lists, with what registering it needs: the {@code target} to send as it is but for
 * the {@code requiredEnv} values, which whoever registers it fills in, and a {@code suggestedToolNamePrefix}.
 */
public record McpCatalogEntryView(String id, String title, String description, String iconUrl, String sourceUrl,
                                  McpTargetView target, List<String> toolNames,
                                  List<McpCatalogEntry.RequiredValue> requiredEnv, String suggestedToolNamePrefix) {

    static McpCatalogEntryView of(McpCatalogEntry entry) {
        return new McpCatalogEntryView(entry.id(), entry.title(), entry.description(), entry.iconUrl(),
                entry.sourceUrl(), entry.target() == null ? null : McpTargetView.ofCatalog(entry.target()),
                entry.toolNames(), entry.requiredEnv(), McpToolNamePrefix.suggest(entry.id(), entry.toolNames()));
    }
}
