package ai.mindconnect.mcp.gateway.admin.ui;

import java.util.List;
import java.util.Locale;

/**
 * MCP gateway admin UI: suggests a registration's tool name prefix from its catalog id, dropping
 * the overlap with the prefix its tools already carry.
 */
final class ToolNamePrefix {

    private ToolNamePrefix() {
    }

    static String suggest(String entryId, List<String> toolNames) {
        String normalisedEntryId = normalise(entryId);
        String firstSegmentAllToolsShare = sharedFirstSegment(toolNames);
        if (firstSegmentAllToolsShare == null || normalisedEntryId.isEmpty()) {
            return normalisedEntryId;
        }
        String overlapWithToolNames = "_" + firstSegmentAllToolsShare;
        if (normalisedEntryId.endsWith(overlapWithToolNames)) {
            return normalisedEntryId.substring(0, normalisedEntryId.length() - overlapWithToolNames.length());
        }
        return normalisedEntryId;
    }

    static String normalise(String value) {
        String cleaned = value == null ? "" : value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        return cleaned.replaceAll("^_+|_+$", "");
    }

    private static String sharedFirstSegment(List<String> toolNames) {
        if (toolNames == null || toolNames.size() < 2) {
            return null;
        }
        String candidate = null;
        for (String name : toolNames) {
            int underscore = name == null ? -1 : name.indexOf('_');
            if (underscore <= 0) {
                return null;
            }
            String segment = name.substring(0, underscore).toLowerCase(Locale.ROOT);
            if (candidate == null) {
                candidate = segment;
            } else if (!candidate.equals(segment)) {
                return null;
            }
        }
        return candidate;
    }
}
