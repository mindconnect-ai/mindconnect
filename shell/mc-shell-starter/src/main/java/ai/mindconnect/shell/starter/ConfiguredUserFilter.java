package ai.mindconnect.shell.starter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Signs every request in as the one configured user while sign-in is off, in the shape a browser login has, so an
 * application reads the same user from the security context in both modes.
 */
final class ConfiguredUserFilter extends OncePerRequestFilter {

    private final OidcUser user;

    ConfiguredUserFilter(String userName) {
        Instant now = Instant.now();
        this.user = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")),
                OidcIdToken.withTokenValue("configured").issuedAt(now).expiresAt(now.plus(Duration.ofDays(3650)))
                        .subject(userName).claim(StandardClaimNames.PREFERRED_USERNAME, userName)
                        .claim(StandardClaimNames.NAME, userName).build());
    }

    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        SecurityContextHolder.setContext(context);
        chain.doFilter(request, response);
    }
}
