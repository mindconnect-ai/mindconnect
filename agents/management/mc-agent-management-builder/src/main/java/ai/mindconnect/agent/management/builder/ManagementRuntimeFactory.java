package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.adapter.file.FileAgentRepositoryPlugin;
import ai.mindconnect.agent.plugin.toolregistry.ToolRegistryPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.skill.adapter.file.FileSkillRepositoryPlugin;
import ai.mindconnect.agent.tool.adapter.file.FileToolRepositoryPlugin;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.namespace.adapter.file.FileNamespacePlugin;
import ai.mindconnect.namespace.adapter.file.FileNamespacePurge;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.user.adapter.file.FileUserPlugin;
import ai.mindconnect.user.plugin.UserPlugin;

/**
 * Makes the installation from what the program said: the session runtime with the tool registry, the
 * management, the users and the namespaces, their stores on files and the directory plugins switched
 * on, in the order the server installs them, on a registry of its own that the management API is then
 * asked from.
 */
final class ManagementRuntimeFactory {

    private ManagementRuntimeFactory() {
    }

    static PluginManagementRuntime create(SessionRuntimeBuilder sessions, ManagementPart part) {
        if (part.dataDirectory == null) {
            throw new IllegalStateException("An installation keeps its sessions and agents on files: "
                    + "call dataDirectory(Path) before build()");
        }
        PluginRegistry registry = new DefaultPluginRegistry();
        // One runtime for many namespaces: the scope is the calling thread's, the namespace local where none is bound.
        ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.withFallback(Scope.local());
        registry.provide(ScopeSupplier.class, () -> scope);
        // In a session, the tools work in the session's working directory.
        sessions.registry(registry).tools(BuiltInTools.all())
                // Binds its tools when the runtime starts: a program has no container that is still starting.
                .plugin(new ToolRegistryPlugin());
        part.registryTools.forEach(tool -> registry.contribute(ToolFactory.class, ToolFactory.of(tool)));
        DirectoryPlugins.install(sessions, registry, part);
        sessions.plugin(new ManagementPlugin())
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileAgentRepositoryPlugin())
                .plugin(new FileSkillRepositoryPlugin())
                .plugin(new FileToolRepositoryPlugin())
                .plugin(new UserPlugin())
                .plugin(new FileUserPlugin())
                .plugin(new NamespacePlugin())
                .plugin(new FileNamespacePlugin());
        // Deleting a namespace removes its folder below the data directory, everything of it.
        registry.contribute(NamespacePurge.class, new FileNamespacePurge(part.dataDirectory));
        part.plugins.forEach(sessions::plugin);
        return new PluginManagementRuntime(sessions.build(), registry, scope);
    }
}
