package ai.mindconnect.agent.starter.session.engine.pg;

import java.util.List;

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
import ai.mindconnect.workflow.persistence.pg.PgWorkflowRepositoryPlugin;

/**
 * Everything in the Postgres database of the registry's {@link DataSource}, a namespace column per
 * table; each repository creates its tables on first use, and the workflows kept on files before are
 * taken over.
 */
public final class PostgresPersistence {

    private PostgresPersistence() {
    }

    public static List<Plugin> plugins() {
        return List.of(new Database(), new PgLlmStorePlugin(), new PgSessionRepositoryPlugin(),
                new PgAgentRepositoryPlugin(), new PgSkillRepositoryPlugin(), new PgLlmCallTraceRepositoryPlugin(),
                new PgTodoListRepositoryPlugin(), new PgUserMemoryRepositoryPlugin(), new PgWorkflowRepositoryPlugin(),
                new PgMigrationPlugin());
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
