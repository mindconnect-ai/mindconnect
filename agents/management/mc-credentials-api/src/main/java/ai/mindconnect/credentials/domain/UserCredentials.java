package ai.mindconnect.credentials.domain;

/**
 * The secret half of a {@link Connection}; kept encrypted at rest.
 *
 * <p>Sealed: extending this is a deliberate design change, not a configuration
 * change. {@link OAuth2UserCreds} covers the OAuth2 case (vendor MCP servers
 * with browser-based consent), {@link ApiKeyCreds} the static-token case
 * (community servers, on-prem connectors), and {@link FormCreds} the case
 * where there is no token at all and somebody types a password — a mailbox
 * over IMAP, an on-prem service with basic auth.
 *
 * <p>Stored with its kind in {@code @type}; {@code CredentialsJsonModule} in
 * mc-credentials-jackson says so to a mapper.
 */
public sealed interface UserCredentials permits OAuth2UserCreds, ApiKeyCreds, FormCreds {}
