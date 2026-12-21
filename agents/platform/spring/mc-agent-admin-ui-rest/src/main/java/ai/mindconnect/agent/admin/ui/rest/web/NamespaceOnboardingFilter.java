package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
import ai.mindconnect.agent.admin.ui.namespace.NamespaceOnboardingGuard;
import ai.mindconnect.agent.admin.ui.namespace.NoAccessUiService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Admin UI namespaces: runs the namespace onboarding once per signed-in session and turns away
 * somebody who is in no namespace.
 */
public class NamespaceOnboardingFilter extends OncePerRequestFilter {

    public static final String NO_ACCESS = NamespaceOnboardingGuard.NO_ACCESS;

    static final String ONBOARDED_SESSION_ATTRIBUTE = NamespaceOnboardingGuard.ONBOARDED_SESSION_ATTRIBUTE;

    public static final String RELOGIN_COOKIE = NoAccessUiService.RELOGIN_COOKIE;

    private final NamespaceOnboardingGuard guard;

    public NamespaceOnboardingFilter(NamespaceOnboarding onboarding) {
        this.guard = new NamespaceOnboardingGuard(onboarding);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        UserId user = signedIn();
        if (user == null || isOpen(request)) {
            chain.doFilter(request, response);
            return;
        }
        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(ONBOARDED_SESSION_ATTRIBUTE) != null) {
            chain.doFilter(request, response);
            return;
        }
        if (guard.turnsAway(user, request.getServerName())) {
            turnAway(request, response);
            return;
        }
        HttpSession created = request.getSession(false);
        if (created != null) created.setAttribute(ONBOARDED_SESSION_ATTRIBUTE, Boolean.TRUE);
        chain.doFilter(request, response);
    }

    private static UserId signedIn() {
        return SecurityCurrentUserResolver.userIdOf(SecurityContextHolder.getContext().getAuthentication())
                .orElse(null);
    }

    private static boolean isOpen(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (request.getContextPath() != null && !request.getContextPath().isEmpty()) {
            path = path.substring(request.getContextPath().length());
        }
        return NamespaceOnboardingGuard.isOpen(request.getMethod(), path);
    }

    private static void turnAway(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains("text/html")) {
            response.sendRedirect(request.getContextPath() + NO_ACCESS);
            return;
        }
        response.sendError(HttpServletResponse.SC_FORBIDDEN, "No namespace");
    }
}
