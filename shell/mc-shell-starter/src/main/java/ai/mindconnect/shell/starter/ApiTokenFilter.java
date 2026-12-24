package ai.mindconnect.shell.starter;

import ai.mindconnect.shell.identity.ShellApiTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/** Makes the owner of the bearer token the caller of the request; a request without a known token stays nobody's. */
final class ApiTokenFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final ShellApiTokenService tokens;

    ApiTokenFilter(ShellApiTokenService tokens) {
        this.tokens = tokens;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authorization != null && authorization.startsWith(BEARER)) {
            tokens.authenticate(authorization.substring(BEARER.length()).strip()).ifPresent(viewer -> {
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(new ShellViewerAuthentication(viewer));
                SecurityContextHolder.setContext(context);
            });
        }
        chain.doFilter(request, response);
    }
}
