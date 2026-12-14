package ai.mindconnect.agent.api.service.access;

import java.util.List;

import ai.mindconnect.common.DomainException;
import ai.mindconnect.namespace.domain.AccessGrant;

/**
 * The groups and grants of the REST API, one method per endpoint, in the request's namespace: a definition named by
 * the path's kind and name; keeping them is {@link AccessEditingService}'s.
 */
public final class AccessApiService {

    private final AccessEditingService editing;

    public AccessApiService(AccessEditingService editing) {
        this.editing = editing;
    }

    public List<Group> getGroups() {
        return editing.getGroups();
    }

    public Group getGroup(String name) {
        return editing.getGroup(name);
    }

    public Group putGroup(String name, GroupEdit edit) {
        return editing.putGroup(name, edit);
    }

    public void deleteGroup(String name) {
        editing.deleteGroup(name);
    }

    /** @throws DomainException INVALID for a kind of definition there is not */
    public List<AccessGrant> getGrants(String kind, String name) {
        return editing.getGrants(AccessEditingService.resource(kind, name));
    }

    public List<AccessGrant> putGrant(String kind, String name, GrantEdit edit) {
        return editing.putGrant(AccessEditingService.resource(kind, name), edit);
    }

    public void deleteGrants(String kind, String name) {
        editing.deleteGrants(AccessEditingService.resource(kind, name));
    }
}
