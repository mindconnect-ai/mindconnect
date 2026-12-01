package ai.mindconnect.credentials.domain;

import java.util.Objects;

/**
 * Static API key / personal access token. No refresh, no expiry.
 */
public record ApiKeyCreds(String value) implements UserCredentials {
    public ApiKeyCreds {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) throw new IllegalArgumentException("API key value must not be blank");
    }
}
