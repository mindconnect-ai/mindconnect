package ai.mindconnect.agent.admin.namespaces;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;

/**
 * Admin UI namespaces screen: who may create a namespace of their own, asked by the "New
 * namespace" button and the personal-namespace offer.
 */
@FunctionalInterface
public interface NamespaceCreatorPolicy {

    boolean includes(UserId user);

    static NamespaceCreatorPolicy asking(Supplier<Optional<AccessGuard>> access) {
        return user -> access.get().map(guard -> guard.allows(user, AccessAction.MANAGE,
                AccessResource.Namespace.toBeCreated())).orElse(false);
    }
}
