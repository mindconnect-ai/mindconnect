package ai.mindconnect.agent.admin.namespaces;

import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;

/**
 * Who may create a namespace of their own, and so become its admin — asked where a person's request
 * arrives: the "New namespace" button and its form, and the offer of a personal namespace. Not asked by
 * {@code NamespaceService.create} itself, which code of the installation calls on its own authority.
 */
@FunctionalInterface
public interface NamespaceCreatorPolicy {

    /** Whether {@code user} may create a namespace. */
    boolean includes(UserId user);

    /**
     * As the installation's access policy answers {@link AccessAction#MANAGE} on
     * {@link AccessResource.Namespace#toBeCreated()} — by default for whom {@code access.namespace-creators}
     * lists and the installation's admins. Without the runtime's access guard nobody may.
     */
    static NamespaceCreatorPolicy asking(Supplier<Optional<AccessGuard>> access) {
        return user -> access.get().map(guard -> guard.allows(user, AccessAction.MANAGE,
                AccessResource.Namespace.toBeCreated())).orElse(false);
    }
}
