package ai.mindconnect.agent.starter.postgres.pg;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.filestore.adapter.pg.PgFileStoreFactory;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.jdbc.plugin.HikariDataSourceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * What the runtime needs beside the stores in Postgres: the {@link Sql} and the data sources they work on.
 * Each repository creates its tables on first use.
 */
public final class PostgresPersistence {

    private PostgresPersistence() {
    }

    /**
     * The {@link Sql} of the default data source for the plugins that ask for it, and the uploads in the
     * database where the file store backend says so. The stores in Postgres are found on the class path and
     * choose themselves by their {@code PersistenceSetting}.
     */
    public static Plugin database() {
        return new Database();
    }

    /**
     * The data sources: the default is the application's pool, every named one
     * ({@code mindconnect.datasource.<name>.url}) a pool of its own.
     */
    public static Plugin dataSources() {
        return new ApplicationDataSources();
    }

    /**
     * The {@link Sql} every Postgres store of the installation works on — the runtime's and those of
     * the plugins beside it — around the runtime's mapper, so a document in the database is the same
     * JSON a file store writes; and the uploads in the database where the file store backend says so.
     * Installed after the file plugin, so its file store is the later answer.
     */
    private static final class Database implements Plugin {

        @Override
        public String name() {
            return "postgres";
        }

        @Override
        public void install(PluginRegistry registry) {
            registry.provide(Sql.class, () -> Sql.of(registry.get(DataSource.class),
                    new Json(registry.get(ObjectMapper.class))));
            if ("postgres".equals(InstallationSetting.fileStorePersistence(registry))) {
                registry.provide(FileStore.class, () -> new PgFileStoreFactory(registry.get(Sql.class),
                        registry.get(ScopeSupplier.class)).fileStore());
            }
        }
    }

    /**
     * The data sources of the installation: the default is the application's pool, so the stores and the
     * application share one; a named one is a HikariCP pool of its own, made on first use from
     * {@code mindconnect.datasource.<name>.*} and closed with the runtime.
     */
    private static final class ApplicationDataSources implements Plugin {

        private HikariDataSourceService named;

        @Override
        public String name() {
            return "datasource-application";
        }

        @Override
        public void install(PluginRegistry registry) {
            named = new HikariDataSourceService(registry.get(SettingService.class));
            registry.provide(DataSourceService.class, () -> name -> DataSourceService.isDefault(name)
                    ? registry.get(DataSource.class) : named.get(name));
        }

        @Override
        public void close() {
            if (named != null) {
                named.close();
            }
        }
    }
}
