package ai.mindconnect.credentials.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** Credentials printed into a log line or an exception message carry no token and no client secret. */
class CredentialsTextTest {

    @Test
    void the_tokens_are_not_in_the_text_of_oauth_credentials() {
        OAuth2UserCreds creds = new OAuth2UserCreds("access-token-value", "refresh-token-value",
                Instant.parse("2026-12-01T10:00:00Z"), List.of("mail.read"), Map.of());

        assertThat(creds.toString()).doesNotContain("access-token-value").doesNotContain("refresh-token-value");
    }

    @Test
    void the_client_secret_is_not_in_the_text_of_a_provider() {
        OAuthProvider provider = new OAuthProvider(UUID.randomUUID(), "google", "google", "client-id",
                "client-secret-value", "https://accounts.example.com/authorize", "https://accounts.example.com/token",
                List.of("mail.read"), true, Map.of(), Map.of());

        assertThat(provider.toString()).contains("client-id").doesNotContain("client-secret-value");
    }
}
