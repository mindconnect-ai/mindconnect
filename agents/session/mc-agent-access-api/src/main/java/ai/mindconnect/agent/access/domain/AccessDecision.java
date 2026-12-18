package ai.mindconnect.agent.access.domain;

/**
 * One answer of the policy, as an {@code AccessAuditListener} is told it: who asked to do what with
 * what, and whether they may.
 */
public record AccessDecision(AccessPrincipal who, AccessAction action, AccessResource what, boolean allowed) {

    public static AccessDecision of(AccessPrincipal who, AccessAction action, AccessResource what, boolean allowed) {
        return new AccessDecision(who, action, what, allowed);
    }

    /** Whether a user was let at what belongs to another user: what an audit keeps beside the refusals. */
    public boolean reachesForeignResource() {
        return allowed && !who.isSystem() && what.ownerIfAny().filter(owner -> !who.is(owner)).isPresent();
    }
}
