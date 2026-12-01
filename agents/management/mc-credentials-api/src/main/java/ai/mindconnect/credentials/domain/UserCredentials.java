package ai.mindconnect.credentials.domain;

/**
 * The secret half of a {@link Connection}; kept encrypted at rest.
 *
 * <p>Sealed: extending this is a deliberate design change, not a configuration
 * change. Stored with its kind in {@code @type}.
 */
public sealed interface UserCredentials permits OAuth2UserCreds, ApiKeyCreds, FormCreds {}
