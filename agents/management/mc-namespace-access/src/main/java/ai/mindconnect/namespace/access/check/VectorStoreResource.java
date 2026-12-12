package ai.mindconnect.namespace.access.check;

import java.util.Optional;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.vectorstore.domain.StoreScope;
import ai.mindconnect.vectorstore.domain.VectorStoreDefinition;
import ai.mindconnect.vectorstore.service.ChatStorePolicy;

/** A vector store as the access policy knows it: a chat's upload store by its chat's rule ({@link ChatStorePolicy}). */
final class VectorStoreResource {

    private VectorStoreResource() {
    }

    /**
     * The store as the installation's access policy knows it: by its name, with the scope it is registered
     * with and the user it belongs to, if any; a chat's store by its name alone is {@code SESSION}.
     *
     * @param registered the store's definition; empty when it has none
     */
    static AccessResource.VectorStore resource(String name, Optional<VectorStoreDefinition> registered) {
        if (registered.isEmpty()) {
            AccessResource.VectorStore store = AccessResource.VectorStore.of(name);
            return ChatStorePolicy.isChatStoreName(name) ? store.withScope(AccessResource.VectorStore.Scope.SESSION) : store;
        }
        return resource(name, registered.get().scope(), registered.get().owner());
    }

    /** A store {@code name} registered with {@code scope}, belonging to {@code owner} if any, as the access policy knows it. */
    static AccessResource.VectorStore resource(String name, StoreScope scope, Optional<UserId> owner) {
        AccessResource.VectorStore scoped = AccessResource.VectorStore.of(name).withScope(switch (scope) {
            case StoreScope.Global ignored -> AccessResource.VectorStore.Scope.GLOBAL;
            case StoreScope.Agent ignored -> AccessResource.VectorStore.Scope.AGENT;
            case StoreScope.Session ignored -> AccessResource.VectorStore.Scope.SESSION;
        });
        return owner.map(scoped::withOwner).orElse(scoped);
    }
}
