package ai.mindconnect.agent.api.service.access;

import java.util.Set;

/**
 * A group's members as a request gives them: e-mail addresses, a bare name qualified with the installation's
 * domain as an invitation's is.
 *
 * @param members every member the group has afterwards; none is a group without members
 */
public record GroupEdit(Set<String> members) {
}
