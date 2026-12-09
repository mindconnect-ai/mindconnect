package ai.mindconnect.agent.access.domain;

import java.util.Locale;

/**
 * A principal may not do what it asked to do with a resource it may see. Where it may not even see the
 * resource, the call answers as for one that does not exist instead, so that nothing tells it is there.
 */
public class AccessDeniedException extends RuntimeException {

    private final transient Principal principal;
    private final AccessAction action;
    private final transient AccessResource resource;

    public AccessDeniedException(Principal principal, AccessAction action, AccessResource resource) {
        super(principal + " may not " + action.name().toLowerCase(Locale.ROOT) + " " + resource);
        this.principal = principal;
        this.action = action;
        this.resource = resource;
    }

    public Principal principal() {
        return principal;
    }

    public AccessAction action() {
        return action;
    }

    public AccessResource resource() {
        return resource;
    }
}
