package ai.mindconnect.agent.access.port.in;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessChange;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessFilter;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.AccessPrincipal;

/**
 * The one answer to "may this principal do this with that". The runtime asks it wherever a session is
 * reached by its id or listed; the default one is composed of the contributed {@code AccessRule}s, and a
 * plugin that provides its own replaces it.
 */
public interface AccessPolicy {

    boolean allows(AccessPrincipal who, AccessAction action, AccessResource what);

    /**
     * Which resources of {@code type} {@code who} may {@code action}, for a store's list query: at least every
     * one {@link #allows} lets through, perhaps more — each one listed is still checked. By default every one,
     * {@linkplain AccessFilter#allImprecise() imprecise}: a policy that cannot say leaves it to the check.
     */
    default AccessFilter filterFor(AccessPrincipal who, AccessAction action, Class<? extends AccessResource> type) {
        return AccessFilter.allImprecise();
    }

    /**
     * As {@link #allows}, for a caller that goes on only if the answer is yes.
     *
     * @throws AccessDeniedException if the answer is no
     */
    default void require(AccessPrincipal who, AccessAction action, AccessResource what) {
        if (!allows(who, action, what)) {
            throw new AccessDeniedException(who, action, what);
        }
    }

    /**
     * Told a change to who may do what — a namespace's group, the grants on a definition — once it is saved,
     * to hand on to whatever keeps the audit trail. By default nobody hears it.
     */
    default void changed(AccessChange change) {
    }
}
