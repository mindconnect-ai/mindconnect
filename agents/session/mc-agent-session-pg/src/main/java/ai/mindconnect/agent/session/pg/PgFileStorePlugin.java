package ai.mindconnect.agent.session.pg;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.filestore.adapter.pg.PgFileStoreFactory;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The uploads in the database the runtime's {@link Sql} works on, where
 * {@link InstallationSetting#fileStorePersistence} says {@code postgres} — by default wherever the
 * installation is in Postgres. Found through {@code ServiceLoader}, so installed after the plugin
 * that keeps them on files: its store is the later answer.
 */
public final class PgFileStorePlugin implements Plugin {

    @Override
    public String name() {
        return "files-pg";
    }

    @Override
    public void install(PluginRegistry registry) {
        if (InstallationSetting.POSTGRES.equals(InstallationSetting.fileStorePersistence(registry))) {
            registry.provide(FileStore.class, () -> new PgFileStoreFactory(registry.get(Sql.class),
                    registry.get(ScopeSupplier.class)).fileStore());
        }
    }
}
