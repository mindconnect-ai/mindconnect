package ai.mindconnect.agent.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The groups claim of the caller's verified token, without Keycloak's leading slash; nothing without a token. */
class TokenGroupClaimTest {

    private final TokenGroupClaim claim = new TokenGroupClaim("groups");

    private static JwtAuthenticationToken token(String user, List<String> groups) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("sub-1")
                .claim(JwtUserConverter.USER_ID_CLAIM, user).claim("groups", groups).build();
        return new JwtAuthenticationToken(jwt, AuthorityUtils.createAuthorityList("ROLE_USER"), user);
    }

    @Test
    void the_tokens_groups_are_named_without_keycloaks_leading_slash() {
        assertThat(claim.namesOf(token("sam", List.of("/support", "billing", " "))))
                .containsExactly("support", "billing");
    }

    @Test
    void without_a_token_nobody_is_in_a_token_group() {
        assertThat(claim.namesOf(null)).isEmpty();
        assertThat(claim.expiryOf(null)).isEmpty();
    }

    @Test
    void the_groups_count_until_the_tokens_expiry() {
        Instant exp = Instant.parse("2030-01-01T00:00:00Z");
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("sub-1").expiresAt(exp)
                .claim("groups", List.of("support")).build();

        assertThat(claim.expiryOf(new JwtAuthenticationToken(jwt))).contains(exp);
        assertThat(claim.expiryOf(token("sam", List.of("support")))).as("a token without exp").isEmpty();
    }
}
