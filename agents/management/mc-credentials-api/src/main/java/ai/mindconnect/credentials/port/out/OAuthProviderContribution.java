package ai.mindconnect.credentials.port.out;

import ai.mindconnect.credentials.domain.OAuthProvider;

/**
 * An app registration a module ships via {@code ServiceLoader}; stored once,
 * then the operator's edits win. Never carries a client secret: whoever has
 * the jar has whatever it carries.
 */
public interface OAuthProviderContribution {

    /**
     * The registration to store when the installation has none of this name, or
     * null while there is nothing to contribute yet (the operator must register
     * the client themselves). Its {@code clientSecret} must be null.
     */
    OAuthProvider provider();

    /**
     * The operator's own client id, when they have one; null or blank leaves
     * {@link #provider()}'s in place. Kept apart so the common override does not
     * restate the endpoints, scopes and PKCE setting.
     */
    default String clientId() {
        return null;
    }

    /**
     * The operator's client secret, for a provider that insists on one. Allowed
     * to hold a real secret because it comes from the installation, not from
     * the jar.
     */
    default String clientSecret() {
        return null;
    }
}
