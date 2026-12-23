package ai.mindconnect.mcp.gateway.domain;

import java.util.List;
import java.util.Locale;

/**
 * Suggests a registration's tool name prefix from its catalog id, dropping the overlap with the prefix its tools
 * already carry: every screen and API that takes a server over from a catalog offers the same one.
 */
public final class McpToolNamePrefix {

    private McpToolNamePrefix() {
    }

    public static String suggest(String entryId, List<String> toolNames) {
        String normalisedEntryId = normalise(entryId);
        String sharedSegment = sharedFirstSegment(toolNames);
        if (sharedSegment == null || normalisedEntryId.isEmpty()) {
            return normalisedEntryId;
        }
        String overlapWithToolNames = "_" + sharedSegment;
        if (normalisedEntryId.endsWith(overlapWithToolNames)) {
            return normalisedEntryId.substring(0, normalisedEntryId.length() - overlapWithToolNames.length());
        }
        return normalisedEntryId;
    }

    public static String normalise(String value) {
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
