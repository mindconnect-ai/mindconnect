package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.vectorstore.domain.IndexDefinition;

import java.util.Optional;

/** Where the indexes of definitions are opened: in a database, on files, or on the heap. */
public interface IndexBackend {

    /**
     * The index of {@code definition} for {@code namespace}, always opened.
     *
     * @throws IllegalStateException when the definition names a database of its own that cannot be used
     */
    IndexOpening open(Namespace namespace, IndexDefinition definition);

    /** The database a pgvector index without a JDBC URL uses, for people; empty when there is none. */
    Optional<String> systemDatabase();

    /** Removes what {@code namespace} kept in the index of {@code definition}, where nothing else does. */
    void purge(Namespace namespace, IndexDefinition definition);

    /** Forgets what was opened or cached for {@code namespace}'s index of {@code definition}. */
    void forget(Namespace namespace, IndexDefinition definition);
}
