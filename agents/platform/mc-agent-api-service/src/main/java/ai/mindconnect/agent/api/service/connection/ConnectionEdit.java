package ai.mindconnect.agent.api.service.connection;

import java.util.Map;

/**
 * What a caller says about an account: the {@code provider} when it is added, its {@code label} and the
 * {@code values} of the provider's form. In a change a secret value left out or blank keeps the stored one.
 */
public record ConnectionEdit(String provider, String label, Map<String, String> values) {
}
