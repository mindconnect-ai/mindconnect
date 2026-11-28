package ai.mindconnect.agent.starter.runtime.engine.pg;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.management.adapter.pg.PgAgentRepositoryPlugin;
import ai.mindconnect.agent.runtime.engine.adapter.pg.PgSessionRepositoryPlugin;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.adapter.pg.PgSkillRepositoryPlugin;
import ai.mindconnect.agent.tools.todo.adapter.pg.PgTodoListRepositoryPlugin;
import ai.mindconnect.agent.tools.usermemory.adapter.pg.PgUserMemoryRepositoryPlugin;
import ai.mindconnect.agent.trace.adapter.pg.PgLlmCallTraceRepositoryPlugin;
import ai.mindconnect.filestore.FileStore;
import ai.mindconnect.filestore.adapter.pg.PgFileStoreFactory;
import ai.mindconnect.jdbc.Json;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.llm.adapter.pg.PgLlmStorePlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.workflow.persistence.pg.PgWorkflowRepositoryPlugin;

/** Everything in one Postgres database, a namespace column per table; each repository creates its tables on first use. */
public final class PostgresStores {

    private PostgresStores() {
    }

    /**
     * @param importFrom      the file stores' data directory, whose workflows are taken over
     * @param namespace       the namespace of the call, for the areas that know no agent scope
     * @param filesInDatabase whether uploads are kept in the database too
     */
    public static List<Plugin> of(Path importFrom, int maxTracesPerSession, Supplier<String> namespace,
                                  DataSource dataSource, boolean filesInDatabase) {
        return List.of(database(dataSource, filesInDatabase), new PgLlmStorePlugin(namespace::get),
                new PgSessionRepositoryPlugin(), new PgAgentRepositoryPlugin(), new PgSkillRepositoryPlugin(),
                new PgLlmCallTraceRepositoryPlugin(maxTracesPerSession), new PgTodoListRepositoryPlugin(),
                new PgUserMemoryRepositoryPlugin(), new PgWorkflowRepositoryPlugin(importFrom, namespace));
    }

    /**
     * The {@link Sql} every Postgres store of the installation works on — the runtime's and those of
     * the plugins beside it — around the runtime's mapper, so a document in the database is the same
     * JSON a file store writes. Installed after the file plugin, so its file store is the later answer.
     */
    private static Plugin database(DataSource dataSource, boolean filesInDatabase) {
        return new Plugin() {
            @Override
            public String name() {
                return "postgres";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.provide(Sql.class, () -> Sql.of(dataSource, new Json(registry.get(ObjectMapper.class))));
                if (filesInDatabase) {
                    registry.provide(FileStore.class, () -> new PgFileStoreFactory(registry.get(Sql.class),
                            registry.get(ScopeSupplier.class)).fileStore());
                }
            }
        };
    }
}
