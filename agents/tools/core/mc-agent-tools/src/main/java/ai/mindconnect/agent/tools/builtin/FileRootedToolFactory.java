package ai.mindconnect.agent.tools.builtin;

import ai.mindconnect.agent.tool.domain.AgentTool;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

import java.util.Optional;

/**
 * Shared base for factories that produce a tool rooted at a base directory
 * (filesystem and document-reading tools). Captures only the default base dir
 * from the environment.
 */
abstract class FileRootedToolFactory implements ToolFactory {
    protected String defaultBaseDir;
    /** Where the files live when not on this machine; empty for the local roots. */
    protected Optional<WorkspaceProvider> workspaces = Optional.empty();

    @Override
    public void bind(ToolEnvironment env) {
        this.defaultBaseDir = env.getString(BaseDirs.DEFAULT_BASE_DIR_KEY).orElse(null);
        this.workspaces = env.get(WorkspaceProvider.class);
    }

    /** The files this call works on: the provider's workspace when one is bound, the session's roots here otherwise. */
    protected WorkspaceFiles files(AgentTool agentTool, Optional<ToolCallScope> caller) {
        FileRoots roots = BaseDirs.roots(caller, agentTool, defaultBaseDir);
        return caller.flatMap(scope -> workspaces.map(p -> p.files(scope, agentTool, roots)))
                .orElseGet(() -> new LocalWorkspaceFiles(roots));
    }

    @Override
    public java.util.Map<String, Object> overridesSchema() {
        java.util.Map<String, Object> baseDir = new java.util.LinkedHashMap<>();
        baseDir.put("type", "string");
        if (defaultBaseDir != null) {
            baseDir.put("default", defaultBaseDir);
        }
        baseDir.put("description", "Base directory this tool operates in, overriding the runtime default.");
        return java.util.Map.of("type", "object", "properties", java.util.Map.of("baseDir", baseDir));
    }
}
