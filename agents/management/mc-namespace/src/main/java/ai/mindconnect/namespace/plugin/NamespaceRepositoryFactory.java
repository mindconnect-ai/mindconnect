package ai.mindconnect.namespace.plugin;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.namespace.port.out.NamespaceRepository;

/**
 * The store of the namespaces in one place — on files, in a database, in memory — which a store plugin
 * provides and the {@link NamespacePlugin} serves. Asked once, when the runtime first needs it.
 */
@FunctionalInterface
public interface NamespaceRepositoryFactory {

    NamespaceRepository namespaces();

    /**
     * Removes what the installation keeps of a deleted namespace in this place — its folder, its rows.
     * Runs after every {@link NamespacePurge}, which may still have to read what this removes; nothing by default.
     */
    default void purge(Namespace namespace) {
    }
}
