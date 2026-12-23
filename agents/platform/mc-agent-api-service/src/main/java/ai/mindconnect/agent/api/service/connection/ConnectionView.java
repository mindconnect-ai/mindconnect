package ai.mindconnect.agent.api.service.connection;

import java.time.Instant;
import java.util.Map;

import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;

/**
 * An account of the caller at a provider as the API answers it: the {@code key} tools refer to it by, whether it
 * is the one used when a call names none, its {@code state} with the reason it cannot be used, and its
 * {@code settings}, which are not secret. {@code signedIn} is true for an account made by signing in at the
 * provider, of which only the label can be changed. Passwords and tokens are never answered.
 */
public record ConnectionView(String id, String provider, String key, String label, String state, String stateDetail,
                             Map<String, String> settings, boolean isDefault, boolean signedIn, Instant createdAt,
                             Instant updatedAt) {

    static ConnectionView of(Connection connection) {
        return new ConnectionView(connection.id().value(), connection.provider(), connection.key(),
                connection.label(), connection.state().name().toLowerCase(), connection.stateDetail(),
                connection.settings(), connection.isDefault(), connection.credentials() instanceof OAuth2UserCreds,
                connection.createdAt(), connection.updatedAt());
    }
}
