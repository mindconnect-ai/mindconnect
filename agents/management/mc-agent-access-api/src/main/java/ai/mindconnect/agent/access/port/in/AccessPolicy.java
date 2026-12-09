package ai.mindconnect.agent.access.port.in;

import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.domain.Principal;

/**
 * The one answer to "may this principal do this with that". The runtime asks it wherever a session is
 * reached by its id or listed; the default one is composed of the contributed {@code AccessRule}s, and a
 * plugin that provides its own replaces it.
 */
public interface AccessPolicy {

    boolean allows(Principal who, AccessAction action, AccessResource what);

    /**
     * As {@link #allows}, for a caller that goes on only if the answer is yes.
     *
     * @throws AccessDeniedException if the answer is no
     */
    default void require(Principal who, AccessAction action, AccessResource what) {
        if (!allows(who, action, what)) {
            throw new AccessDeniedException(who, action, what);
        }
    }
}
