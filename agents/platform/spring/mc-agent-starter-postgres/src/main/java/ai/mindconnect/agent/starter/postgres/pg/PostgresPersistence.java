package ai.mindconnect.agent.starter.postgres.pg;

import ai.mindconnect.agent.starter.session.PostgresTaskQueue;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.taskqueue.service.TaskQueuePlugin;
import ai.mindconnect.filestore.adapter.pg.PgFileStoreFactory;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.jdbc.plugin.DataSourceService;
import ai.mindconnect.jdbc.plugin.HikariDataSourceService;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.jdbc.JdbcSharedStateStore;
import ai.mindconnect.taskqueue.jdbc.JdbcTaskStore;
import org.springframework.core.env.Environment;

/**
 * What the runtime needs beside the stores in Postgres: the {@link Sql} and the data sources they work on,
 * and the turns' task queue in the database. Each repository creates its tables on first use.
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

    /** The turns' task queue in the database, which the session starter installs where it is asked for. */
    public static PostgresTaskQueue taskQueue(Environment environment) {
        return new PostgresTaskQueue(new JdbcTaskQueue(environment));
    }

    /**
     * The turns' tasks in the database, which several nodes share, each claiming with a lease; and what
     * they share, each session's line of turns, beside them — a restart that kept the turns must not
     * forget their order. Finished tasks are kept for the task monitor as long as
     * {@code mindconnect.task-queue.retention} says, an hour unless set.
     */
    private static final class JdbcTaskQueue implements Plugin {

        private final Environment environment;

        JdbcTaskQueue(Environment environment) {
            this.environment = environment;
        }

        @Override
        public String name() {
            return "task-queue-jdbc";
        }

        @Override
        public void install(PluginRegistry registry) {
            registry.provide(TaskQueue.class, () -> {
                TaskStore store = new JdbcTaskStore(registry.get(DataSource.class),
                        Optional.ofNullable(environment.getProperty("mindconnect.task-queue.node-id"))
                                .filter(id -> !id.isBlank()).orElseGet(JdbcTaskQueue::defaultNodeId),
                        environment.getProperty("mindconnect.task-queue.lease", Duration.class, Duration.ofSeconds(30)),
                        registry.get(JsonMapperFactory.class))
                        .initSchema();
                return TaskQueuePlugin.localQueue(store, registry);
            });
            registry.provide(SharedStateStore.class, () -> new JdbcSharedStateStore(registry.get(DataSource.class),
                    registry.get(JsonMapperFactory.class)).initSchema());
        }

        private static String defaultNodeId() {
            String host;
            try {
                host = InetAddress.getLocalHost().getHostName();
            } catch (UnknownHostException e) {
                host = "node";
            }
            return host + "-" + ProcessHandle.current().pid();
        }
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
