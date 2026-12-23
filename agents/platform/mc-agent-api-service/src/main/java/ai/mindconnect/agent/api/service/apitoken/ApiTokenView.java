package ai.mindconnect.agent.api.service.apitoken;

import java.time.Instant;

import ai.mindconnect.user.domain.ApiToken;

/**
 * An API token of the caller as the API answers it: its name, a {@code hint} of the secret to tell tokens apart,
 * and when it was made, expires ({@code null}: never) and was last used. The secret itself is not kept.
 */
public record ApiTokenView(String id, String name, String hint, Instant createdAt, Instant expiresAt,
                           Instant lastUsedAt) {

    static ApiTokenView of(ApiToken token) {
        return new ApiTokenView(token.id().value(), token.name(), token.hint(), token.createdAt(), token.expiresAt(),
                token.lastUsedAt());
    }
}
