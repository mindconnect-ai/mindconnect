package ai.mindconnect.namespace.plugin;

import ai.mindconnect.namespace.port.out.NamespaceRepository;

/**
 * The store of the namespaces in one place — on files, in a database, in memory — which a store plugin
 * provides and the {@link NamespacePlugin} serves. Asked once, when the runtime first needs it.
 */
@FunctionalInterface
public interface NamespaceRepositoryFactory {

    NamespaceRepository namespaces();
}
