package ai.mindconnect.agent.tools.document;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

/**
 * Base-dir lookup for document tools. Mirrors the equivalent helper in the
 * builtin-tools module so each module remains independently deployable.
 */
final class DocBaseDirs {
    private DocBaseDirs() {}

    static final String DEFAULT_BASE_DIR_KEY = "defaultBaseDir";

    /**
     * Where a document tool may go in this scope: the session's working
     * directory as the base — else the tool's override, the default, the
     * home — and the session's additional directories beside it.
     */
    static ai.mindconnect.agent.tool.domain.FileRoots roots(ai.mindconnect.agent.tool.domain.ToolCallScope scope,
                                                    AgentTool tool, String defaultBaseDir) {
        String fallback = resolve(tool, defaultBaseDir);
        return scope == null
                ? ai.mindconnect.agent.tool.domain.FileRoots.of(java.nio.file.Path.of(fallback))
                : scope.fileRoots(fallback);
    }

    /** The session's working directory first, then the tool's override, the default, the home. */
    static String resolve(ai.mindconnect.agent.tool.domain.ToolCallScope scope, AgentTool tool, String defaultBaseDir) {
        if (scope != null && scope.hasWorkingDir()) return scope.workingDir();
        return resolve(tool, defaultBaseDir);
    }

    static String resolve(AgentTool tool, String defaultBaseDir) {
        Object configured = tool.overrides().get("baseDir");
        if (configured instanceof String s && !s.isBlank()) return s;
        if (defaultBaseDir != null && !defaultBaseDir.isBlank()) return defaultBaseDir;
        return System.getProperty("user.home");
    }

    static abstract class FileRooted implements ToolFactory {
        protected String defaultBaseDir;
        /** Where the files live when not on this machine; empty for the local roots. */
        protected java.util.Optional<WorkspaceProvider> workspaces = java.util.Optional.empty();

        @Override public void bind(ToolEnvironment env) {
            this.defaultBaseDir = env.getString(DEFAULT_BASE_DIR_KEY).orElse(null);
            this.workspaces = env.get(WorkspaceProvider.class);
        }

        /** The provider's workspace when one is bound, the session's roots here otherwise. */
        protected WorkspaceFiles files(AgentTool agentTool, ai.mindconnect.agent.tool.domain.ToolCallScope scope) {
            ai.mindconnect.agent.tool.domain.FileRoots roots = roots(scope, agentTool, defaultBaseDir);
            return workspaces.map(p -> p.files(scope, agentTool, roots)).orElseGet(() -> new LocalWorkspaceFiles(roots));
        }

        @Override public java.util.Map<String, Object> overridesSchema() {
            java.util.Map<String, Object> baseDir = new java.util.LinkedHashMap<>();
            baseDir.put("type", "string");
            if (defaultBaseDir != null) {
                baseDir.put("default", defaultBaseDir);
            }
            baseDir.put("description", "Base directory this tool operates in, overriding the runtime default.");
            return java.util.Map.of("type", "object", "properties", java.util.Map.of("baseDir", baseDir));
        }
    }

    /**
     * Why {@code target} cannot be read as a document — missing, or no regular
     * file — or {@code null} when it can. When the workspace does not answer
     * (a remote one refusing or timing out) it says so rather than "does not
     * exist", which would send the model off to write the file anew.
     */
    static String fileError(WorkspaceFiles files, java.nio.file.Path target, String relative) {
        java.util.Optional<ai.mindconnect.agent.tool.domain.WorkspaceEntry> entry;
        try {
            entry = files.stat(target);
        } catch (java.io.IOException e) {
            return couldNotCheck(relative, e);
        }
        if (entry.isEmpty()) return "Error: file does not exist: " + relative;
        if (!entry.get().regularFile()) return "Error: not a regular file: " + relative;
        return null;
    }

    /** The answer when the workspace could not say whether {@code relative} is there. */
    static String couldNotCheck(String relative, java.io.IOException e) {
        return "Error: could not check " + relative + " — the workspace did not answer ("
                + e.getMessage() + "). The file may well exist; do not recreate it, try again later.";
    }
}
