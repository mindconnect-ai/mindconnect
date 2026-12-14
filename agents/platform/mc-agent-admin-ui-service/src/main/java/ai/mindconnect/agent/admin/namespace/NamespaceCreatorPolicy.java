package ai.mindconnect.agent.admin.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;

/**
 * Admin UI namespaces screen: who may create a namespace of their own, asked by the "New
 * namespace" button and the personal-namespace offer.
 */
@FunctionalInterface
public interface NamespaceCreatorPolicy {

    boolean includes(UserId user);

    static NamespaceCreatorPolicy asking(ManagementRuntime runtime) {
        return user -> runtime.find(AccessGuard.class).map(guard -> guard.allows(user, AccessAction.MANAGE,
                AccessResource.Namespace.toBeCreated())).orElse(false);
    }
}
