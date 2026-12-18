package ai.mindconnect.agent.tools.mail;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.FileRoots;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.WorkspaceFiles;
import ai.mindconnect.agent.tool.port.out.WorkspaceProvider;
import ai.mindconnect.agent.tool.service.FileRootedToolProvider;
import ai.mindconnect.agent.tool.service.LocalWorkspaceFiles;

import java.util.Optional;

/**
 * The session's workspace — the one {@code file_read} and {@code document_outline}
 * work in — for a tool that carries a file into it. Found the way the runtime's
 * own file tools find it: the host's {@link WorkspaceProvider} when there is one
 * (a virtual environment), this machine under the session's working directory
 * otherwise.
 *
 * <p>Unlike those tools it does not fall back to the server's home when the
 * session has no directory: a file put there would sit where every user's chat
 * could read it. The binding's own base directory or the runtime's default count;
 * with neither, there is no workspace.
 */
public final class Workspace {

    private final Optional<WorkspaceProvider> provider;
    private final String defaultBaseDir;

    public Workspace(Optional<WorkspaceProvider> provider, String defaultBaseDir) {
        this.provider = provider == null ? Optional.empty() : provider;
        this.defaultBaseDir = defaultBaseDir;
    }

    /** The host's provider and default directory, as the file tools take them. */
    public static Workspace of(ToolEnvironment env) {
        return new Workspace(env.find(WorkspaceProvider.class),
                env.findString(ToolEnvironment.DEFAULT_BASE_DIR).orElse(null));
    }

    /** No provider, no default: only a session's own directory. */
    public static Workspace local() {
        return new Workspace(Optional.empty(), null);
    }

    /** The workspace for this call; empty for a call outside a scope, or with no directory and no provider. */
    public Optional<WorkspaceFiles> files(Optional<ToolCallScope> caller, ToolBinding binding) {
        if (caller.isEmpty()) return Optional.empty();
        ToolCallScope scope = caller.get();
        if (provider.isPresent()) return Optional.of(provider.get().files(scope, binding));
        Optional<FileRoots> roots = FileRoots.of(scope.directories());
        if (roots.isEmpty()) roots = configured(binding).map(scope::fileRoots);
        return roots.map(LocalWorkspaceFiles::new);
    }

    /** The binding's own base directory, else the runtime's default. */
    private Optional<String> configured(ToolBinding binding) {
        Object own = binding == null ? null : binding.overrides().get(FileRootedToolProvider.BASE_DIR);
        if (own instanceof String s && !s.isBlank()) return Optional.of(s);
        return defaultBaseDir == null || defaultBaseDir.isBlank() ? Optional.empty() : Optional.of(defaultBaseDir);
    }
}
