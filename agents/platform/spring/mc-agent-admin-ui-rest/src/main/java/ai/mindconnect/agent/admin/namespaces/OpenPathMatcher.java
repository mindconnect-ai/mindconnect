package ai.mindconnect.agent.admin.namespaces;

import java.util.List;

/**
 * Matches a request against a list of open paths, at path-segment boundaries only. An entry
 * is a path prefix, open to every method, or a method, a space and a prefix
 * ({@code "GET /api/agents"}), open to that method alone.
 */
final class OpenPathMatcher {

    private OpenPathMatcher() {
    }

    /**
     * Whether a {@code method} request to {@code path} is opened by one of {@code open}: the
     * entry names no method or this one, and the path is the entry's prefix or lies below it —
     * {@code /login} opens {@code /login} and {@code /login/x}, not {@code /loginx}. A prefix
     * ending in {@code /} opens everything below it.
     */
    static boolean matches(String method, String path, List<String> open) {
        for (String entry : open) {
            int space = entry.indexOf(' ');
            if (space >= 0 && !entry.substring(0, space).equalsIgnoreCase(method)) continue;
            String prefix = entry.substring(space + 1);
            if (path.equals(prefix) || path.startsWith(prefix.endsWith("/") ? prefix : prefix + "/")) return true;
        }
        return false;
    }
}
