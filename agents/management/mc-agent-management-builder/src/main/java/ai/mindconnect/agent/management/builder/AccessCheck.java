package ai.mindconnect.agent.management.builder;

import java.util.Map;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.Principal;
import ai.mindconnect.agent.access.port.in.AccessPolicy;
import ai.mindconnect.agent.access.port.in.PrincipalResolver;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.Session;

/**
 * The installation's {@link AccessPolicy} asked for a scope: its principal, as the {@link PrincipalResolver}
 * makes it, may do what with which session, agent or other resource. Looked up when asked, so a policy a
 * plugin provides counts.
 */
final class AccessCheck {

    private final PluginManagementRuntime runtime;

    AccessCheck(PluginManagementRuntime runtime) {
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

    /** @throws AccessDeniedException if {@code who} may not run a session on {@code agent}; no agent, no question */
    void requireUse(Principal who, AgentDefinition agent) {
        if (agent != null && agent.name() != null) {
            require(who, AccessAction.USE, AccessResource.Agent.of(agent.name()));
        }
    }

    /** As {@link #requireUse(Principal, AgentDefinition)} for a stored agent; one that does not exist is the management's to refuse. */
    void requireUse(Principal who, AgentId agent) {
        Scope where = new Scope(who.namespace(), who.user(), Map.of());
        runtime.callIn(where, () -> runtime.agentManagement().findAgentById(agent))
                .ifPresent(found -> requireUse(who, found.definition()));
    }

    /** Whether {@code where} may read {@code session}: one it may not is, to it, one that does not exist. */
    boolean reads(Scope where, Session session) {
        return allows(principalOf(where), AccessAction.READ, of(session));
    }

    static AccessResource.Session of(Session session) {
        return AccessResource.Session.of(session.id(), session.userId());
    }
}
