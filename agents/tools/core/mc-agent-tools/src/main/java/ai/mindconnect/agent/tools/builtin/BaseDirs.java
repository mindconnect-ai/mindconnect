package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;

import java.util.Optional;

/**
 * Resolves the working base directory for a file-rooted tool. The session's
 * working directory wins — it is where the user is, chosen for this very
 * conversation; then the tool's own {@code baseDir} override, then the
 * runtime-supplied default, finally {@code user.home}.
 */
final class BaseDirs {
    private BaseDirs() {}

    /** Key used by file-rooted tool factories to look up the default base dir in the environment. */
    static final String DEFAULT_BASE_DIR_KEY = "defaultBaseDir";

    /**
     * Where a file-rooted tool may go in this scope: the session's working
     * directory as the base — else the tool's override, the default, the
     * home — and the session's additional directories beside it.
     */
    static FileRoots roots(Optional<ToolCallScope> caller, ToolBinding tool, String defaultBaseDir) {
        String fallback = resolve(tool, defaultBaseDir);
        return caller.map(scope -> scope.fileRoots(fallback)).orElse(FileRoots.of(java.nio.file.Path.of(fallback)));
    }

    static String resolve(Optional<ToolCallScope> caller, ToolBinding tool, String defaultBaseDir) {
        return caller.flatMap(ToolCallScope::workingDirectory).map(java.nio.file.Path::toString)
                .orElseGet(() -> resolve(tool, defaultBaseDir));
    }

    /** Without a session: the tool's override, the default, the home. */
    static String resolve(ToolBinding tool, String defaultBaseDir) {
        Object configured = tool.overrides().get("baseDir");
        if (configured instanceof String s && !s.isBlank()) return s;
        if (defaultBaseDir != null && !defaultBaseDir.isBlank()) return defaultBaseDir;
        return System.getProperty("user.home");
    }
}
