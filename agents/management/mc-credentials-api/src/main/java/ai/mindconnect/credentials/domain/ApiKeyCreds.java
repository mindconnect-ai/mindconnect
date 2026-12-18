package ai.mindconnect.credentials.domain;

import java.util.Objects;

/**
 * A static API key or personal access token; no refresh, no expiry.
 */
public record ApiKeyCreds(String value) implements UserCredentials {
    public ApiKeyCreds {
        Objects.requireNonNull(value, "value");
        if (value.isBlank()) throw new IllegalArgumentException("API key value must not be blank");
    }

    /** The key never travels into a log or an exception message. */
    @Override
    public String toString() {
        return "ApiKeyCreds[***]";
    }
}
