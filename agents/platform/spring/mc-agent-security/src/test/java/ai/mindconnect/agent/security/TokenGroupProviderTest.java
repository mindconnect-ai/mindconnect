package ai.mindconnect.agent.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;

/**
 * The groups claim of the request's token become access groups, for the request's caller and for nobody
 * else, and not off a request at all.
 */
class TokenGroupProviderTest {

    private final TokenGroupProvider provider = new TokenGroupProvider("groups");

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static void signIn(String user, List<String> groups) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject("sub-1")
                .claim(JwtUserConverter.USER_ID_CLAIM, user).claim("groups", groups).build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, AuthorityUtils.createAuthorityList("ROLE_USER"), user));
    }

    @Test
    void the_callers_token_groups_are_named_with_the_prefix_and_without_keycloaks_leading_slash() {
        signIn("sam", List.of("/support", "billing"));

        assertThat(provider.groupsOf(UserId.of("sam"), Namespace.DEFAULT))
                .containsExactlyInAnyOrder("group:support", "group:billing");
    }

    @Test
    void the_token_answers_for_its_own_user_alone() {
        signIn("sam", List.of("/support"));

        assertThat(provider.groupsOf(UserId.of("anna"), Namespace.DEFAULT)).isEmpty();
    }

    @Test
    void off_a_request_nobody_is_in_a_token_group() {
        assertThat(provider.groupsOf(UserId.of("sam"), Namespace.DEFAULT)).isEmpty();
    }
}
