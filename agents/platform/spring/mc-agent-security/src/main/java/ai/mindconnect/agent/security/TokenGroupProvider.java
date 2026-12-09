package ai.mindconnect.agent.security;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.port.out.GroupProvider;
import ai.mindconnect.agent.scope.Namespace;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * The groups the identity provider puts the caller of the current request in, from one claim of their
 * token — a bearer JWT or the ID token of a browser login — as {@value #PREFIX}{@code <name>}: Keycloak's
 * {@code groups} claim lists {@code /support}, which becomes {@code group:support}. The token is the
 * request's, so it answers for the request's caller alone and for nobody else: asked about another user,
 * or off a request, it knows no groups.
 */
public final class TokenGroupProvider implements GroupProvider {

    /** What a group of the token is named with, apart from the groups the installation names itself. */
    public static final String PREFIX = "group:";

    private final String claim;

    /** @param claim the claim that lists the groups, such as {@code groups} */
    public TokenGroupProvider(String claim) {
        this.claim = claim;
    }

    @Override
    public Set<String> groupsOf(UserId user, Namespace namespace) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!SecurityCurrentUserResolver.userIdOf(authentication).filter(user::equals).isPresent()) {
            return Set.of();
        }
        return claimed(authentication).stream()
                .map(name -> name.startsWith("/") ? name.substring(1) : name)
                .filter(name -> !name.isBlank())
                .map(name -> PREFIX + name)
                .collect(Collectors.toUnmodifiableSet());
    }

    private Collection<String> claimed(Authentication authentication) {
        List<String> names = null;
        if (authentication instanceof JwtAuthenticationToken jwt) {
            names = jwt.getToken().getClaimAsStringList(claim);
        } else if (authentication.getPrincipal() instanceof OidcUser oidc) {
            names = oidc.getClaimAsStringList(claim);
        }
        return names == null ? List.of() : names;
    }
}
