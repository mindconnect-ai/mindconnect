package ai.mindconnect.agent.management.builder;

import java.util.List;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.migration.AppliedMigration;
import ai.mindconnect.agent.migration.MigrationRunner;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Brings every namespace's data up to this version, with the migrations it has not had: the
 * installation's own namespace at once, as the runtime starts and before any of its work does, and any
 * other the first time it is bound afterwards — a namespace bound for the first time waits for it. The own namespace is the one
 * a call outside any scope works in, which binds nothing: migrated only when a worker first bound it,
 * it would have its migrations run over what the program had written meanwhile. What is no namespace's,
 * such as the tasks of the queue, is migrated with the own namespace, before the queue opens.
 */
final class StartupMigrationPlugin implements Plugin {

    /** Whether the data is migrated at all; off for an installation whose data somebody else migrates. */
    static final Setting<Boolean> ENABLED = Setting.flag("migrations.enabled",
            "whether the data of every namespace is migrated to this version").defaultsTo(true);

    private static final Logger log = LoggerFactory.getLogger(StartupMigrationPlugin.class);

    private final ScopeSupplier scope;
    private final Namespace startup;
    private PluginRegistry registry;

    StartupMigrationPlugin(ScopeSupplier scope, Namespace startup) {
        this.scope = scope;
        this.startup = startup;
    }

    @Override
    public String name() {
        return "startup-migrations";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(ENABLED);
    }

    @Override
    public void install(PluginRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void start() {
        if (!registry.setting(ENABLED)) {
            return;
        }
        Consumer<Namespace> migrate = namespace -> {
            MigrationRunner migrationRunner = registry.get(MigrationRunner.class);
            // The installation's own namespace, or the one a runtime fixed to it has: the first to be migrated.
            boolean own = namespace.equals(startup) || !(scope instanceof ThreadBoundScopeSupplier);
            List<AppliedMigration> ran = own ? migrationRunner.runWithInstallation() : migrationRunner.run();
            for (AppliedMigration applied : ran) {
                log.info("Migration {} ({}) in namespace {}: {}", applied.id(), applied.version(),
                        namespace.value(), applied.report());
            }
            log.info("Data of namespace {} at version {}", namespace.value(),
                    migrationRunner.dataVersion().orElse("(none migrated)"));
        };
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            // As the system: the user whose request entered the namespace first must not narrow what is migrated.
            NamespaceFirstUse firstUse = new NamespaceFirstUse("Migrating data",
                    namespace -> bound.runIn(Scope.system(namespace), () -> migrate.accept(namespace)));
            bound.onBind(firstUse);
            bound.runIn(Scope.system(startup), () -> {
                firstUse.ensure(startup);
            });
        } else {
            // A runtime fixed to one namespace migrates that one, as the system: the scope it was given may name a user.
            scope.runAsSystem(() -> migrate.accept(scope.namespace()));
        }
    }
}
