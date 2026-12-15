package ai.mindconnect.agent.api.service.access;

import ai.mindconnect.namespace.domain.NamespaceRole;

/**
 * A member of a namespace, as {@code AccessManagement.getMembers()} lists them: an address — of somebody who may
 * never have signed in — in a role. As a body that sets a member, the address is the path's.
 *
 * @param email the member's e-mail address
 * @param role  {@code admin} or {@code user}
 */
public record Member(String email, NamespaceRole role) {
}
