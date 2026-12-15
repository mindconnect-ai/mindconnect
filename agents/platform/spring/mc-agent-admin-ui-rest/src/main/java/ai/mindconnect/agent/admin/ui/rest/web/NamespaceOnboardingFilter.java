package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.admin.namespace.NamespaceOnboarding;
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
import java.util.List;
import java.util.Objects;

/**
 * Admin UI namespaces: runs the namespace onboarding once per signed-in session and turns away
 * somebody who is in no namespace.
 */
public class NamespaceOnboardingFilter extends OncePerRequestFilter {

    public static final String NO_ACCESS = NoAccessUiService.PAGE;

    static final String ONBOARDED_SESSION_ATTRIBUTE = "mindconnect.namespace.onboarded";

    public static final String RELOGIN_COOKIE = NoAccessUiService.RELOGIN_COOKIE;

    private static final List<String> OPEN_WITHOUT_NAMESPACE = List.of(
            NO_ACCESS, "/admin/logout", "/logout", "/login", "/error",
            "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/", "/favicon.ico",
            "/.well-known/");

    private final NamespaceOnboarding onboarding;

    public NamespaceOnboardingFilter(NamespaceOnboarding onboarding) {
        this.onboarding = Objects.requireNonNull(onboarding, "onboarding");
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
        NamespaceOnboarding.Outcome outcome = onboarding.onboard(user, request.getServerName());
        if (outcome == NamespaceOnboarding.Outcome.NO_NAMESPACE) {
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
        if (path.equals("/")) return false;
        return OpenPathMatcher.matches(request.getMethod(), path, OPEN_WITHOUT_NAMESPACE);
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
