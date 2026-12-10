package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.IndexDefinition;
import ai.mindconnect.vectorstore.domain.IndexKind;
import ai.mindconnect.vectorstore.service.IndexOpening;

import java.util.Optional;

/**
 * Opens the indexes of one {@link IndexKind}: pgvector tables, directories of files. An adapter plugin
 * contributes one ({@code registry.contribute(EmbeddingIndexProvider.class, …)}); the {@link VectorStorePlugin}
 * asks the one of a definition's kind, and falls back to files — or the heap — when it cannot.
 */
public interface EmbeddingIndexProvider {

    IndexKind kind();

    /**
     * The index of {@code definition} for {@code namespace} and where it lives, for people; or why it cannot
     * be opened here — pgvector without a database, a database without the extension.
     */
    IndexOpening open(Namespace namespace, IndexDefinition definition);

    /** The database a pgvector index without a JDBC URL uses, for people; empty when there is none. */
    default Optional<String> systemDatabase() {
        return Optional.empty();
    }

    /** Removes what {@code namespace} kept in the index where the namespace purge does not reach. */
    default void purge(Namespace namespace, IndexDefinition definition) {
    }

    /** Forgets what is cached of {@code namespace}'s index of {@code definition}. */
    default void forget(Namespace namespace, IndexDefinition definition) {
    }
}
