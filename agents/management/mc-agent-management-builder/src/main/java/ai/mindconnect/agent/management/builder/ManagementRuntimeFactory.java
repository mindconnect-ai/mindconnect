package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.common.assembly.OptionalModule;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SharedSetting;

/**
 * Makes the installation from what the program said: the session runtime with the installation's
 * plugins and the program's after them, on the program's registry or one of its own, installed in the
 * installation's own namespace and not started; started, the data of each namespace is migrated before
 * it is first used.
 */
final class ManagementRuntimeFactory {

    /** The stores in Postgres, which choose themselves where the persistence names Postgres. */
    private static final OptionalModule POSTGRES_STORES = OptionalModule.ours("mc-agent-postgres-bundle",
            "ai.mindconnect.agent.session.adapter.pg.PgSessionRepositoryPlugin");

    private ManagementRuntimeFactory() {
    }

    static PluginManagementRuntime create(SessionRuntimeBuilder sessionRuntimeBuilder, ManagementPart part) {
        if (part.dataDirectory == null) {
            throw new IllegalStateException("An installation keeps its sessions and agents on files: "
                    + "call dataDirectory(Path) before build()");
        }
        PluginRegistry registry = part.registry != null ? part.registry : new DefaultPluginRegistry();
        // The runtime's one supplier: the scope is the calling thread's, the home scope where none is bound.
        ThreadBoundScopeSupplier scope = part.scope != null ? part.scope : ScopeSupplier.withHome(Scope.local());
        registry.provide(ScopeSupplier.class, () -> scope);
        // The registry itself, for a host that asks the runtime for it: runtime.get(PluginRegistry.class).
        registry.provide(PluginRegistry.class, () -> registry);
        // Before the plugins are chosen: which stores are on files decides which of them are installed.
        SettingService settingService = registry.get(SettingService.class);
        part.typedSettings.forEach(typed -> settingService.set(typed.name(), typed.value()));
        if (settingService.get(PersistenceSetting.class).kind() == Persistence.POSTGRES) {
            POSTGRES_STORES.require("persistence.kind=postgres");
        }
        // First, after what the host installed itself: the areas beside the agents, which the agents' plugins use.
        AreaPlugins.of(registry, part).forEach(registry::install);
        sessionRuntimeBuilder.registry(registry);
        if (!part.userHomes) {
            // In a session, the tools work in the session's working directory; in the users' homes the
            // tools are the registry's alone, switched on by whoever runs the installation.
            sessionRuntimeBuilder.builtInTools(BuiltInTools.all());
        }
        part.registryTools.forEach(tool -> registry.contribute(ToolFactory.class, ToolFactory.of(tool)));
        InstallationPlugins.of(sessionRuntimeBuilder, registry, part).forEach(sessionRuntimeBuilder::plugin);
        part.plugins.forEach(sessionRuntimeBuilder::plugin);
        // A kind left out goes for the sessions' default plugins too, but not for a plugin of that
        // kind the program hands over itself: the session builder would leave that one out as well.
        part.left.stream().filter(left -> part.plugins.stream().noneMatch(given -> given.getClass() == left))
                .forEach(sessionRuntimeBuilder::without);
        // Start-up work — the first look at the stores — runs in the installation's own namespace: the home's,
        // else the setting's, where a strict scope would otherwise refuse the unbound thread.
        Namespace configured = new Namespace(registry.setting(SharedSetting.NAMESPACE));
        Namespace startup = scope.home().map(Scope::namespace).orElse(configured);
        sessionRuntimeBuilder.plugin(new StartupMigrationPlugin(scope, startup));
        sessionRuntimeBuilder.plugin(StoredSecretRewrite.plugin(scope, startup));
        sessionRuntimeBuilder.plugin(new SessionRetentionSchedule(scope, startup));
        SessionRuntime runtime = StartupScope.call(scope, startup, sessionRuntimeBuilder::install);
        // A home the program gave fixes the runtime to the home's namespace; the runtime's own home does not.
        Namespace only = part.scope == null ? null : scope.home().map(Scope::namespace).orElse(null);
        return new PluginManagementRuntime(runtime, registry, scope, only, startup);
    }
}
