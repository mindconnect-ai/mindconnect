package ai.mindconnect.vectorstore.adapter.pg;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * Whether the embedding index can live in a database: a plain {@code postgres} image has no {@code vector}
 * extension, and then the index stays in files, with one warning that says how to change that.
 */
final class PgvectorProbe {

    private static final Logger log = LoggerFactory.getLogger(PgvectorProbe.class);

    /**
     * The answer per database, JVM-wide: a runtime builds its vector stores more than once, and asks — and
     * warns — once.
     */
    private static final Map<DataSource, Optional<String>> PGVECTOR = Collections.synchronizedMap(new WeakHashMap<>());

    private PgvectorProbe() {
    }

    /**
     * Why the embedding index cannot live in {@code dataSource}, or empty when it can: the database cannot
     * be reached (asked every time — it may come back), or it has no {@code vector} extension and the user
     * may not create it (asked once per database; the first "no" is logged as a warning naming the fix,
     * and holds until restart).
     */
    static Optional<String> problem(DataSource dataSource) {
        try (var connection = dataSource.getConnection()) {
            if (!connection.isValid(5)) {
                return Optional.of("cannot be reached");
            }
        } catch (SQLException e) {
            return Optional.of("cannot be reached (" + oneLine(e.getMessage()) + ")");
        }
        return PGVECTOR.computeIfAbsent(dataSource, ds -> PgEmbeddingIndex.enableExtension(ds)
                .map(reason -> {
                    log.warn("Vector stores: the database has no pgvector extension ({}). Templates, "
                            + "instances and members are kept in Postgres, but the embedding index stays in "
                            + "files under <data dir>/<namespace>/embeddings. To keep it in Postgres, install "
                            + "pgvector into the Postgres image and restart. Keep the image's C library (an "
                            + "existing postgres:16-alpine data directory needs an Alpine build of pgvector — a "
                            + "Debian image changes the text collation).", oneLine(reason));
                    return Optional.of("has no pgvector extension (" + oneLine(reason) + ")");
                })
                .orElse(Optional.empty()));
    }

    private static String oneLine(String message) {
        return message == null ? "" : message.replaceAll("\\s+", " ").strip();
    }
}
