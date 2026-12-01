package ai.mindconnect.credentials.domain;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * An OAuth app registration, edited via the admin UI, with the
 * {@code clientSecret} encrypted at rest. {@link #name()} is the lookup key,
 * stable across edits.
 *
 * <p>{@link #extraAuthzParams()} is appended verbatim to the authorization
 * URL (e.g. Atlassian's {@code audience}, Google's {@code access_type}).
 * {@link #additionalParams()} is a free-form bag for configuration that
 * doesn't warrant a top-level field — same idea as
 * {@code LlmConfig.additionalParams}.
 */
public record OAuthProvider(
        UUID id,
        String name,
        String kind,
        String clientId,
        String clientSecret,
        String authzUrl,
        String tokenUrl,
        List<String> defaultScopes,
        boolean usePkce,
        Map<String, String> extraAuthzParams,
        Map<String, Object> additionalParams
) {

    public OAuthProvider {
        Objects.requireNonNull(id,        "id");
        Objects.requireNonNull(name,      "name");
        Objects.requireNonNull(kind,      "kind");
        Objects.requireNonNull(clientId,  "clientId");
        Objects.requireNonNull(authzUrl,  "authzUrl");
        Objects.requireNonNull(tokenUrl,  "tokenUrl");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (kind.isBlank()) throw new IllegalArgumentException("kind must not be blank");
        defaultScopes    = defaultScopes    == null ? List.of() : List.copyOf(defaultScopes);
        extraAuthzParams = extraAuthzParams == null ? Map.of()  : Map.copyOf(extraAuthzParams);
        additionalParams = additionalParams == null ? Map.of()  : Map.copyOf(additionalParams);
    }

    /** Returns a copy with a new {@code clientSecret}; everything else preserved. */
    public OAuthProvider withClientSecret(String newClientSecret) {
        return new OAuthProvider(id, name, kind, clientId, newClientSecret,
                authzUrl, tokenUrl, defaultScopes, usePkce, extraAuthzParams, additionalParams);
    }

    /** The client secret never travels into a log or an exception message. */
    @Override
    public String toString() {
        return "OAuthProvider[" + name + " (" + kind + "), clientId=" + clientId + ", authzUrl=" + authzUrl
                + ", tokenUrl=" + tokenUrl + "]";
    }
}
