package ai.mindconnect.agent.management.builder;

import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.migration.AppliedMigration;
import ai.mindconnect.agent.migration.MigrationRunner;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.StartupScope;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * Brings every namespace's data up to this version, with the migrations it has not had, the first
 * time the namespace is bound after the build — a namespace bound for the first time waits for it —
 * or at once where the runtime works in one fixed scope.
 */
final class StartupMigrations {

    /** Whether the data is migrated at all; off for an installation whose data somebody else migrates. */
    static final Setting<Boolean> ENABLED = Setting.flag("migrations.enabled",
            "whether the data of every namespace is migrated to this version").defaultsTo(true);

    private static final Logger log = LoggerFactory.getLogger(StartupMigrations.class);

    private StartupMigrations() {
    }

    static void prepare(PluginRegistry registry, ScopeSupplier scope, Namespace startup) {
        if (!registry.setting(ENABLED)) {
            return;
        }
        Consumer<Namespace> migrate = namespace -> {
            MigrationRunner migrations = registry.get(MigrationRunner.class);
            for (AppliedMigration applied : migrations.run()) {
                log.info("Migration {} ({}) in namespace {}: {}", applied.id(), applied.version(),
                        namespace.value(), applied.report());
            }
            log.info("Data of namespace {} at version {}", namespace.value(),
                    migrations.dataVersion().orElse("(none migrated)"));
        };
        if (scope instanceof ThreadBoundScopeSupplier bound) {
            bound.onBind(new NamespaceFirstUse("Migrating data", migrate));
        } else {
            StartupScope.run(scope, startup, () -> migrate.accept(startup));
        }
    }
}
