package ai.mindconnect.agent.access.port.out;

import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDecision;

/**
 * Told every decision of the default policy, after it is made: the base of an audit trail, which keeps
 * the refusals and every time a user was let at another user's resource
 * ({@link AccessDecision#reachesForeignResource()}) — and every change to a namespace's groups and grants
 * ({@link #onChanged}). A listener that fails changes no decision.
 */
@FunctionalInterface
public interface AccessAuditListener {

    void onDecided(AccessDecision decision);

    /** Told a change to a namespace's groups, to the grants on one of its definitions or to the definition, once saved. */
    default void onChanged(AccessChange change) {
    }
}
