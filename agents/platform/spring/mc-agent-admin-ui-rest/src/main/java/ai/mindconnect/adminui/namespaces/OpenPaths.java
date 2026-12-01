package ai.mindconnect.adminui.namespaces;

import java.util.List;

/** Matches a request path against a list of open paths, at path-segment boundaries only. */
final class OpenPaths {

    private OpenPaths() {
    }

    /**
     * Whether {@code path} is one of {@code open} or lies below one: {@code /login} opens
     * {@code /login} and {@code /login/x}, not {@code /loginx}. An entry ending in {@code /}
     * opens everything below it.
     */
    static boolean matches(String path, List<String> open) {
        for (String entry : open) {
            if (path.equals(entry) || path.startsWith(entry.endsWith("/") ? entry : entry + "/")) return true;
        }
        return false;
    }
}
