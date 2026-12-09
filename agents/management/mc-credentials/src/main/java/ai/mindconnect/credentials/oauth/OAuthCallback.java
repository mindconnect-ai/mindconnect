package ai.mindconnect.credentials.oauth;

/**
 * What came back from the provider's sign-in, together with what was
 * remembered since {@link OAuthConnections#begin}: everything
 * {@link OAuthConnections#complete} needs to store the connection.
 *
 * <pre>{@code
 * oauth.complete(user, OAuthCallback.of("microsoft", "ms-graph", code)
 *         .withLabel("Microsoft").withCodeVerifier(verifier).withRedirectUri(redirectUri));
 * }</pre>
 *
 * @param connectionProvider what the connection is stored under — the
 *                           {@code ConnectionSpec}'s provider, which may
 *                           differ from the app registration's name
 * @param providerName       the app registration the user signed in through
 * @param label              what to call it; null names it after its key, and
 *                           the user renames it afterwards if they like
 * @param code               the code the provider sent back
 * @param codeVerifier       the PKCE verifier remembered since the start
 * @param redirectUri        the redirect the start named; the provider wants it again
 */
public record OAuthCallback(String connectionProvider, String providerName, String label, String code,
                            String codeVerifier, String redirectUri) {

    /**
     * A callback for a connection of {@code connectionProvider} through
     * {@code providerName}, without label, verifier or redirect.
     */
    public static OAuthCallback of(String connectionProvider, String providerName, String code) {
        return new OAuthCallback(connectionProvider, providerName, null, code, null, null);
    }

    /** What to call it; {@code null} names it after its key. */
    public OAuthCallback withLabel(String label) {
        return new OAuthCallback(connectionProvider, providerName, label, code, codeVerifier, redirectUri);
    }

    public OAuthCallback withCodeVerifier(String codeVerifier) {
        return new OAuthCallback(connectionProvider, providerName, label, code, codeVerifier, redirectUri);
    }

    public OAuthCallback withRedirectUri(String redirectUri) {
        return new OAuthCallback(connectionProvider, providerName, label, code, codeVerifier, redirectUri);
    }
}
