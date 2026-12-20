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
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.Ordered;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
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

    private final ThreadBoundScopeSupplier scope;
    private final Namespace startup;
    private PluginRegistry registry;

    StartupMigrationPlugin(ThreadBoundScopeSupplier scope, Namespace startup) {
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
        // The last to prepare: after every plugin's own first look at the stores.
        registry.before(RegistryHook.START, RegistryHook.preparing(this::prepare), Ordered.LAST);
    }

    private void prepare() {
        if (!registry.getSetting(ENABLED)) {
            return;
        }
        Consumer<Namespace> migrate = namespace -> {
            MigrationRunner migrationRunner = registry.get(MigrationRunner.class);
            // The installation's own namespace: the first to be migrated.
            boolean own = namespace.equals(startup);
            List<AppliedMigration> ran = own ? migrationRunner.runWithInstallation() : migrationRunner.run();
            for (AppliedMigration applied : ran) {
                log.info("Migration {} ({}) in namespace {}: {}", applied.id(), applied.version(),
                        namespace.value(), applied.report());
            }
            log.info("Data of namespace {} at version {}", namespace.value(),
                    migrationRunner.dataVersion().orElse("(none migrated)"));
        };
        // As the system: the user whose request entered the namespace first must not narrow what is migrated.
        NamespaceFirstUse firstUse = new NamespaceFirstUse("Migrating data",
                namespace -> scope.runIn(systemIn(namespace), () -> migrate.accept(namespace)));
        scope.onBind(firstUse);
        scope.runIn(systemIn(startup), () -> firstUse.ensure(startup));
    }

    /** The system of {@code namespace}, with the attributes of the home scope where it is the home's. */
    private Scope systemIn(Namespace namespace) {
        return scope.home().filter(home -> home.namespace().equals(namespace))
                .map(home -> Scope.system(namespace).withAttributes(home.attributes()))
                .orElseGet(() -> Scope.system(namespace));
    }
}
