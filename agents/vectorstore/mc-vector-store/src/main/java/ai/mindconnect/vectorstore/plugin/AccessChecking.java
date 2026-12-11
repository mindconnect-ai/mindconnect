package ai.mindconnect.vectorstore.plugin;

import ai.mindconnect.agent.access.port.in.AccessGrantFollower;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.vectorstore.port.in.VectorStoreService;
import ai.mindconnect.vectorstore.service.AccessCheckedVectorStoreService;

/** The one {@link VectorStoreService} the registry hands out: checked by the installation's access guard. */
final class AccessChecking {

    private AccessChecking() {
    }

    /**
     * {@code unchecked} behind the registry's access guard and grant follower, the user of a chat known from its
     * session, in the namespace of the registry's scope.
     */
    static VectorStoreService of(VectorStoreService unchecked, PluginRegistry registry) {
        return new AccessCheckedVectorStoreService(unchecked, () -> registry.find(AccessGuard.class),
                () -> registry.find(AccessGrantFollower.class),
                chat -> registry.find(SessionRepository.class).flatMap(sessions -> sessions.findById(chat))
                        .map(Session::userId),
                () -> registry.find(ScopeSupplier.class).orElseGet(ScopeSupplier::local).namespace());
    }
}
