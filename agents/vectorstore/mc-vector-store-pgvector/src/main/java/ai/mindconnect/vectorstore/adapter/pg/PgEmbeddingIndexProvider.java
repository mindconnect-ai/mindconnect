package ai.mindconnect.vectorstore.adapter.pg;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.jdbc.Sql;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.plugin.EmbeddingIndexProvider;
import ai.mindconnect.vectorstore.service.IndexOpening;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * pgvector indexes, in the database a definition names, else the application's, else the one
 * {@code vector-store.url} names. Refuses — and says why — where there is no database or it has no
 * pgvector; the vector-store plugin then decides between files and an error.
 */
public final class PgEmbeddingIndexProvider implements EmbeddingIndexProvider {

    private static final Logger log = LoggerFactory.getLogger(PgEmbeddingIndexProvider.class);

    private final IndexDatabases databases;
    private final Supplier<JsonMapperFactory> jsonMapperFactory;
    /** {@code <kind> persistence}, said when there is no database at all. */
    private final String persistence;

    PgEmbeddingIndexProvider(IndexDatabases databases, Supplier<JsonMapperFactory> jsonMapperFactory, String persistence) {
        this.databases = databases;
        this.jsonMapperFactory = jsonMapperFactory;
        this.persistence = persistence;
    }

    @Override
    public IndexKind kind() {
        return IndexKind.PGVECTOR;
    }

    @Override
    public IndexOpening open(Namespace namespace, IndexDefinition definition) {
        Optional<DataSource> database = databases.database(definition);
        if (database.isEmpty()) {
            return IndexOpening.refused("no database for pgvector (" + persistence + ")");
        }
        Optional<String> problem = PgvectorProbe.problem(database.get());
        if (problem.isPresent()) {
            return IndexOpening.refused(definition.url()
                    .map(url -> "the database " + IndexDatabases.withoutCredentials(url))
                    .orElse(databases.isInApplicationDatabase(definition) ? "the application's Postgres"
                            : "the vector-store database") + " " + problem.get());
        }
        String where = definition.url().map(IndexDatabases::withoutCredentials)
                .orElseGet(() -> databases.systemDatabase().orElse("the application's database"));
        return IndexOpening.opened(new PgEmbeddingIndex(Sql.of(database.get()), ScopeSupplier.withHome(namespace),
                        definition.effectiveTable(), jsonMapperFactory.get()),
                "Postgres (pgvector), " + where + " — table " + definition.effectiveTable());
    }

    @Override
    public Optional<String> systemDatabase() {
        return databases.systemDatabase();
    }

    /** Clears an index in a database of its own; the namespace purge clears the application's database by itself. */
    @Override
    public void purge(Namespace namespace, IndexDefinition definition) {
        if (databases.isInApplicationDatabase(definition)) {
            return;
        }
        databases.database(definition).ifPresent(database -> {
            try {
                Sql.of(database).update("DELETE FROM " + definition.effectiveTable() + " WHERE namespace = ?",
                        namespace.value());
            } catch (RuntimeException e) {
                log.warn("Index '{}' of namespace '{}' could not be cleared: {}", definition.name(),
                        namespace.value(), e.getMessage());
            }
        });
    }
}
