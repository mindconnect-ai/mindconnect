package ai.mindconnect.agent.starter.postgres.pg;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.adapter.pg.PgAgentRepositoryPlugin;
import ai.mindconnect.agent.migration.adapter.pg.PgMigrationPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.pg.PgSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.agent.skill.adapter.pg.PgSkillRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.pg.PgTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.pg.PgUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.pg.PgLlmCallTraceRepositoryPlugin;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.filestore.adapter.pg.PgFileStoreFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.adapter.pg.PgLlmStorePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.LoggingTaskListener;
import ai.mindconnect.taskqueue.SharedStateStore;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskStore;
import ai.mindconnect.taskqueue.jdbc.JdbcSharedStateStore;
import ai.mindconnect.taskqueue.jdbc.JdbcTaskStore;
import org.springframework.core.env.Environment;
import ai.mindconnect.workflow.persistence.pg.PgWorkflowRepositoryPlugin;

/**
 * Everything in the Postgres database of the registry's {@link DataSource}, a namespace column per
 * table; each repository creates its tables on first use, and the workflows kept on files before are
 * taken over.
 */
public final class PostgresPersistence {

    private PostgresPersistence() {
    }

    /** The stores, and the turns' task queue in the database where {@code mindconnect.task-queue.store=jdbc} says so. */
    public static List<Plugin> plugins(Environment environment) {
        List<Plugin> plugins = new ArrayList<>(List.of(new Database(), new PgLlmStorePlugin(), new PgSessionRepositoryPlugin(),
                new PgAgentRepositoryPlugin(), new PgSkillRepositoryPlugin(), new PgLlmCallTraceRepositoryPlugin(),
                new PgTodoListRepositoryPlugin(), new PgUserMemoryRepositoryPlugin(), new PgWorkflowRepositoryPlugin(),
                new PgMigrationPlugin()));
        if ("jdbc".equalsIgnoreCase(environment.getProperty("mindconnect.task-queue.store", "memory"))) {
            plugins.add(new JdbcTaskQueue(environment));
        }
        return plugins;
    }

    /**
     * The turns' tasks in the database, which several nodes share, each claiming with a lease; and what
     * they share, each session's line of turns, beside them — a restart that kept the turns must not
     * forget their order. Finished tasks are kept for the task monitor unless
     * {@code mindconnect.task-queue.retention} says otherwise.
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
                LocalTaskQueue queue = new LocalTaskQueue(store);
                queue.addListener(LoggingTaskListener.failuresOnly());
                queue.withRetention(environment.getProperty("mindconnect.task-queue.retention", Duration.class));
                Optional.ofNullable(environment.getProperty("mindconnect.task-queue.maintenance-interval", Duration.class))
                        .ifPresent(queue::withMaintenanceInterval);
                return queue;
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
            if ("postgres".equals(InstallationSetting.fileStoreBackend(registry))) {
                registry.provide(FileStore.class, () -> new PgFileStoreFactory(registry.get(Sql.class),
                        registry.get(ScopeSupplier.class)).fileStore());
            }
        }
    }
}
