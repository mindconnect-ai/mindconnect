package ai.mindconnect.vectorstore.service;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.NamespaceFirstUse;
import ai.mindconnect.agent.scope.ScopeSupplier;

import java.util.List;

/**
 * What happens once per namespace and process before its stores are used: the repositories filled from a
 * former place ({@link RepositoryImport}), then the stores from before 0.9 brought into the index
 * ({@link LegacyImport}). A failure is logged and the namespace counts as prepared; the next start tries again.
 */
public final class NamespacePreparation {

    private final ScopeSupplier scope;
    private final NamespaceFirstUse firstUse;

    public NamespacePreparation(ScopeSupplier scope, List<RepositoryImport> repositoryImports, LegacyImport legacyImport,
                                VectorStoreFactory vectorStoreFactory) {
        this.scope = scope;
        this.firstUse = new NamespaceFirstUse("Importing the vector stores of before", namespace -> {
            repositoryImports.forEach(RepositoryImport::importNamespace);
            legacyImport.importInto(namespace, vectorStoreFactory::indexFor, vectorStoreFactory::embeddingModelOf);
        });
    }

    /** Prepares the namespace the current call works in, unless that happened in this process. */
    public void ensure() {
        firstUse.ensure(scope.namespace());
    }

    /** The next use of {@code namespace} prepares it again — it was deleted. */
    public void forget(Namespace namespace) {
        firstUse.forget(namespace);
    }
}
