package ai.mindconnect.agent.security;

import java.util.List;

import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * The groups the identity provider puts a request's caller in, from one claim of their verified token — a
 * bearer JWT or the ID token of a browser login: Keycloak's {@code groups} claim lists {@code /support}, which
 * is the group {@code support}. The request's scope carries them for the caller ({@link TokenGroupAttribute}),
 * so that they count in the work the request starts, a turn on a worker thread included, as the access groups
 * {@code group:<name>}.
 */
public final class TokenGroupClaim {

    private final String claim;

    /** @param claim the claim that lists the groups, such as {@code groups} */
    public TokenGroupClaim(String claim) {
        this.claim = claim;
    }

    /** The group names of the token behind {@code authentication}, without Keycloak's leading slash; none without a token. */
    public List<String> namesOf(Authentication authentication) {
        List<String> names = null;
        if (authentication instanceof JwtAuthenticationToken jwt) {
            names = jwt.getToken().getClaimAsStringList(claim);
        } else if (authentication != null && authentication.getPrincipal() instanceof OidcUser oidc) {
            names = oidc.getClaimAsStringList(claim);
        }
        return names == null ? List.of() : names.stream()
                .map(name -> name.startsWith("/") ? name.substring(1) : name)
                .filter(name -> !name.isBlank())
                .toList();
    }
}
