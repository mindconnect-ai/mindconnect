package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.Principal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;

/**
 * The installation's {@link AccessPolicy} asked for a scope: its principal, as the {@link PrincipalResolver}
 * makes it, may do what with which session. Looked up when asked, so a policy a plugin provides counts.
 */
final class SessionAccessCheck {

    private final PluginManagementRuntime runtime;

    SessionAccessCheck(PluginManagementRuntime runtime) {
        this.runtime = runtime;
    }

    Principal principalOf(Scope scope) {
        return runtime.get(PrincipalResolver.class).principalOf(scope);
    }

    boolean allows(Principal who, AccessAction action, AccessResource what) {
        return runtime.get(AccessPolicy.class).allows(who, action, what);
    }

    /** @throws AccessDeniedException if {@code who} may not */
    void require(Principal who, AccessAction action, AccessResource what) {
        runtime.get(AccessPolicy.class).require(who, action, what);
    }

    /** Whether {@code where} may read {@code session}: one it may not is, to it, one that does not exist. */
    boolean reads(Scope where, Session session) {
        return allows(principalOf(where), AccessAction.READ, of(session));
    }

    static AccessResource.Session of(Session session) {
        return AccessResource.Session.of(session.id(), session.userId());
    }
}
