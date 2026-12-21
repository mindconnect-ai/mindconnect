package ai.mindconnect.agent.admin.namespace;

import java.util.List;

/**
 * Admin UI namespaces: matches a request against the open paths ("/prefix" or "GET /prefix") at
 * path-segment boundaries.
 */
public final class OpenPathMatcher {

    private OpenPathMatcher() {
    }

    public static boolean matches(String method, String path, List<String> open) {
        for (String entry : open) {
            int space = entry.indexOf(' ');
            if (space >= 0 && !entry.substring(0, space).equalsIgnoreCase(method)) continue;
            String prefix = entry.substring(space + 1);
            if (path.equals(prefix) || path.startsWith(prefix.endsWith("/") ? prefix : prefix + "/")) return true;
        }
        return false;
    }
}
