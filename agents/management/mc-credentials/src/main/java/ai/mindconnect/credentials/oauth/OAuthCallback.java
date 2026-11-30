package ai.mindconnect.credentials.oauth;

/**
 * What came back from the provider's sign-in, together with what was
 * remembered since {@link OAuthConnections#begin}: everything
 * {@link OAuthConnections#complete} needs to store the connection.
 *
 * <pre>{@code
 * oauth.complete(user, OAuthCallback.of("microsoft", "ms-graph", code)
 *         .label("Microsoft").codeVerifier(verifier).redirectUri(redirectUri).build());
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

    /** Starts a callback for a connection of {@code connectionProvider} through {@code providerName}. */
    public static Builder of(String connectionProvider, String providerName, String code) {
        return new Builder(connectionProvider, providerName, code);
    }

    /** Collects the remaining values of an {@link OAuthCallback}. */
    public static final class Builder {

        private final String connectionProvider;
        private final String providerName;
        private final String code;
        private String label;
        private String codeVerifier;
        private String redirectUri;

        private Builder(String connectionProvider, String providerName, String code) {
            this.connectionProvider = connectionProvider;
            this.providerName = providerName;
            this.code = code;
        }

        public Builder label(String label) {
            this.label = label;
            return this;
        }

        public Builder codeVerifier(String codeVerifier) {
            this.codeVerifier = codeVerifier;
            return this;
        }

        public Builder redirectUri(String redirectUri) {
            this.redirectUri = redirectUri;
            return this;
        }

        public OAuthCallback build() {
            return new OAuthCallback(connectionProvider, providerName, label, code, codeVerifier, redirectUri);
        }
    }
}
