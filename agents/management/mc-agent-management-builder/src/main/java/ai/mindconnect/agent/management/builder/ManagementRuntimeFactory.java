package ai.mindconnect.agent.management.builder;

import java.util.Set;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.port.out.SubAgentInheritance;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.namespace.adapter.file.FileNamespacePlugin;
import ai.mindconnect.namespace.adapter.file.FileNamespacePurge;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Makes the installation from what the program said: the session runtime with the installation's
 * plugins and the program's after them, on the program's registry or one of its own, built in the
 * installation's own namespace, and the data of each namespace migrated before it is first used.
 */
final class ManagementRuntimeFactory {

    private ManagementRuntimeFactory() {
    }

    static PluginManagementRuntime create(SessionRuntimeBuilder sessions, ManagementPart part) {
        if (part.dataDirectory == null) {
            throw new IllegalStateException("An installation keeps its sessions and agents on files: "
                    + "call dataDirectory(Path) before build()");
        }
        PluginRegistry registry = part.registry != null ? part.registry : new DefaultPluginRegistry();
        // One runtime for many namespaces: the scope is the calling thread's, the namespace local where none is bound.
        ScopeSupplier scope = part.scope != null ? part.scope : ThreadBoundScopeSupplier.withFallback(Scope.local());
        registry.provide(ScopeSupplier.class, () -> scope);
        // A sub-agent works where its caller works; what the installation keeps of the caller's session
        // alone — the stored agent it follows, its title, its attachments — stays the caller's. A host
        // that provides its own rule keeps it.
        registry.provideDefault(SubAgentInheritance.class, () -> Set.of(Session.WORKING_DIRECTORY,
                Session.ADDITIONAL_DIRECTORIES)::contains);
        sessions.registry(registry);
        if (!part.userHomes) {
            // In a session, the tools work in the session's working directory; in the users' homes the
            // tools are the registry's alone, switched on by whoever runs the installation.
            sessions.tools(BuiltInTools.all());
        }
        part.registryTools.forEach(tool -> registry.contribute(ToolFactory.class, ToolFactory.of(tool)));
        InstallationPlugins.of(sessions, registry, part).forEach(sessions::plugin);
        if (part.stores == null && !part.left.contains(FileNamespacePlugin.class)) {
            // Deleting a namespace removes its folder below the data directory, everything of it.
            registry.contribute(NamespacePurge.class, new FileNamespacePurge(part.dataDirectory));
        }
        part.plugins.forEach(sessions::plugin);
        // A kind left out goes for the sessions' default plugins too, but not for a plugin of that
        // kind the program hands over itself: the session builder would leave that one out as well.
        part.left.stream().filter(left -> part.plugins.stream().noneMatch(given -> given.getClass() == left))
                .forEach(sessions::without);
        // Start-up work — the first look at the stores — runs in the installation's own namespace;
        // a strict scope would otherwise refuse the unbound thread.
        Namespace startup = new Namespace(registry.setting(NamespacePlugin.DEFAULT_NAMESPACE));
        SessionRuntime runtime = StartupScope.call(scope, startup, sessions::build);
        StartupMigrations.prepare(registry, scope, startup);
        return new PluginManagementRuntime(runtime, registry, scope);
    }
}
