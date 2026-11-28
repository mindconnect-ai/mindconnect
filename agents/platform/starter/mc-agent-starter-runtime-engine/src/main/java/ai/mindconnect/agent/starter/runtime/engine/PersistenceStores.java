package ai.mindconnect.agent.starter.runtime.engine;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import javax.sql.DataSource;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.runtime.engine.pg.PostgresStores;
import ai.mindconnect.llm.gateway.LlmRepositoryPlugin;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Where the installation keeps what it keeps, as {@code mindconnect.persistence}
 * says — on files, in memory, in Postgres: the one repository plugin of each
 * area for that place, installed together.
 */
final class PersistenceStores implements Plugin {

    private final String persistence;
    private final Path dataDir;
    private final int maxTracesPerSession;
    private final ScopeSupplier scope;
    private final Supplier<DataSource> dataSource;
    private final boolean filesInDatabase;

    /**
     * @param dataDir         where the stores on files go, and under the other places the few
     *                        things that stay files — a workflow's own files
     * @param dataSource      asked only under Postgres
     * @param filesInDatabase under Postgres, whether uploads are kept in the database too
     */
    PersistenceStores(String persistence, Path dataDir, int maxTracesPerSession, ScopeSupplier scope,
                      Supplier<DataSource> dataSource, boolean filesInDatabase) {
        this.persistence = persistence;
        this.dataDir = dataDir;
        this.maxTracesPerSession = maxTracesPerSession;
        this.scope = scope;
        this.dataSource = dataSource;
        this.filesInDatabase = filesInDatabase;
    }

    @Override
    public String name() {
        return "stores";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.install(new LlmRepositoryPlugin());
        stores().forEach(registry::install);
    }

    private List<Plugin> stores() {
        Supplier<String> namespace = () -> scope.namespace().value();
        return switch (persistence) {
            case "postgres" -> PostgresStores.of(dataDir, maxTracesPerSession, namespace, dataSource.get(),
                    filesInDatabase);
            case "memory" -> InMemoryStores.of(dataDir, maxTracesPerSession, namespace);
            default -> FileStores.of(dataDir, maxTracesPerSession, namespace);
        };
    }
}
