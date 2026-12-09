package ai.mindconnect.agent.tools.builtin;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Accepts the slightly-off path arguments models produce (misspelt keys,
 * {@code ~}, absolute paths) and turns them into something usable, or fails
 * with a message the model can correct itself from.
 */
public final class ToolPaths {

    /** Common LLM aliases for the {@code path} argument. */
    public static final List<String> PATH_ALIASES =
            List.of("path", "filename", "file_path", "file", "filepath", "name");

    /** Common LLM aliases for the {@code content} argument. */
    public static final List<String> CONTENT_ALIASES =
            List.of("content", "text", "body", "data");

    private ToolPaths() {}

    /** The value of the first of {@code aliases} with a non-empty value, or {@code null}. */
    public static String firstString(Map<String, Object> arguments, List<String> aliases) {
        for (String key : aliases) {
            Object v = arguments.get(key);
            if (v != null) {
                String s = v.toString();
                if (!s.isEmpty()) return s;
            }
        }
        return null;
    }

    /**
     * {@code ~} and {@code $HOME} expanded, an absolute path inside {@code baseDir}
     * made relative to it; one outside is returned as-is for the caller's sandbox
     * check to reject.
     */
    public static String normalise(String raw, Path baseDir) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return s;

        String home = System.getProperty("user.home");
        if (home != null && !home.isEmpty()) {
            if (s.equals("~")) {
                s = home;
            } else if (s.startsWith("~/")) {
                s = home + s.substring(1);
            } else if (s.startsWith("$HOME")) {
                s = home + s.substring("$HOME".length());
            } else if (s.startsWith("${HOME}")) {
                s = home + s.substring("${HOME}".length());
            }
        }

        Path asPath = Path.of(s);
        if (asPath.isAbsolute()) {
            Path normalised = asPath.normalize();
            if (normalised.startsWith(baseDir)) {
                Path relative = baseDir.relativize(normalised);
                return relative.toString().isEmpty() ? "." : relative.toString();
            }
        }
        return s;
    }

    /** Names the accepted keys and the ones sent, so the next attempt can fix itself. */
    public static String missingArgError(String canonicalName,
                                          List<String> aliases,
                                          Map<String, Object> arguments) {
        return "Error: '" + canonicalName + "' is required (also accepted: "
                + String.join(", ", aliases.subList(1, aliases.size()))
                + "). Received keys: " + arguments.keySet();
    }
}
