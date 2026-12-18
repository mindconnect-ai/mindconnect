package ai.mindconnect.agent.tool.service;

import java.util.Optional;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.schema.Schema;

/**
 * Base for providers of tools working under the session's roots, locally or in a bound workspace.
 */
public abstract class FileRootedToolProvider implements ToolProvider {

    /** The override naming the directory a tool works in instead of the configured default. */
    public static final String BASE_DIR = "baseDir";

    protected String defaultBaseDir;
    /** Where the files live when not on this machine; empty for the local roots. */
    protected Optional<WorkspaceProvider> workspaces = Optional.empty();

    @Override
    public void bind(ToolEnvironment env) {
        this.defaultBaseDir = env.findString(ToolEnvironment.DEFAULT_BASE_DIR).orElse(null);
        this.workspaces = env.find(WorkspaceProvider.class);
    }

    /** The files this call works on: the provider's workspace when one is bound, the session's roots here otherwise. */
    protected WorkspaceFiles files(ToolRequest request) {
        FileRoots roots = roots(request.caller(), request.binding(), defaultBaseDir);
        return request.caller().flatMap(scope -> workspaces.map(provider -> provider.files(scope, request.binding())))
                .orElseGet(() -> new LocalWorkspaceFiles(roots));
    }

    @Override
    public Optional<Schema> overridesSchema(String toolName) {
        return Optional.of(Schema.object().prop(BASE_DIR, Schema.string()
                .description("Base directory this tool works in instead of the configured default.")
                .defaultValue(defaultBaseDir)));
    }

    /**
     * Where a tool may go in this scope: the session's working directory as the base, else the
     * tool's override, the default, the home; the session's additional directories beside it.
     */
    public static FileRoots roots(Optional<ToolCallScope> caller, ToolBinding tool, String defaultBaseDir) {
        return caller.orElse(ToolCallScope.NONE).fileRoots(baseDir(tool, defaultBaseDir));
    }

    /** Without a session: the tool's override, the default, the home. */
    public static String baseDir(ToolBinding tool, String defaultBaseDir) {
        if (tool.overrides().get(BASE_DIR) instanceof String configured && !configured.isBlank()) return configured;
        if (defaultBaseDir != null && !defaultBaseDir.isBlank()) return defaultBaseDir;
        return System.getProperty("user.home");
    }
}
