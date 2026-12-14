package ai.mindconnect.agent.api.service.access;

import java.util.Set;

import ai.mindconnect.agent.access.domain.AccessAction;

/**
 * Who may use a definition, as a request gives it.
 *
 * @param grantees {@code group:<name>} and {@code user:<email>} entries; with the namespace's managers, the only
 *                 ones who may use and see it
 * @param action   {@code USE}, which reading comes with; {@code USE} when left out
 */
public record GrantEdit(Set<String> grantees, AccessAction action) {
}
