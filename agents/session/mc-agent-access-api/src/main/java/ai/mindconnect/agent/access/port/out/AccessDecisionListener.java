package ai.mindconnect.agent.access.port.out;

import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDecision;

/**
 * Told every decision of the default policy, after it is made: the base of an audit trail, which keeps
 * the refusals and every time a user was let at another user's resource
 * ({@link AccessDecision#reachesForeignResource()}) — and every change to a namespace's groups and grants
 * ({@link #changed}). A listener that fails changes no decision.
 */
@FunctionalInterface
public interface AccessDecisionListener {

    void decided(AccessDecision decision);

    /** Told a change to a namespace's groups or to the grants on one of its definitions, once it is saved. */
    default void changed(AccessChange change) {
    }
}
