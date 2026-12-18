package ai.mindconnect.namespace.access.service;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessPrincipal;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessVote;
import ai.mindconnect.agent.access.port.out.AccessRule;

import java.util.Set;

/**
 * Who may create a namespace, and so become its admin: the installation grants it, no namespace can — the
 * {@value AccessPrincipal#NAMESPACE_CREATOR}s and the installation's admins. Creating one is
 * {@link AccessAction#MANAGE} on {@link AccessResource.Namespace#toBeCreated()}.
 */
final class NamespaceCreationAccessRule implements AccessRule {

    @Override
    public AccessVote vote(AccessPrincipal who, AccessAction action, AccessResource what) {
        boolean creating = what instanceof AccessResource.Namespace namespace && namespace.idIfAny().isEmpty()
                && action == AccessAction.MANAGE;
        return creating && (who.inGroup(AccessPrincipal.NAMESPACE_CREATOR)
                || who.inGroup(AccessPrincipal.INSTALLATION_ADMIN)) ? AccessVote.ALLOW : AccessVote.ABSTAIN;
    }

    @Override
    public Set<Class<? extends AccessResource>> concerns() {
        return Set.of(AccessResource.Namespace.class);
    }
}
