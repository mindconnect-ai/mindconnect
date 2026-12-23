package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.admin.namespace.NamespaceAccessGuard;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.function.Predicate;

/**
 * Admin UI namespaces: answers 403 where {@link NamespaceAccessGuard} refuses the signed-in caller. The voice
 * WebSockets' handshakes pass no interceptor, the scope binding admits members only.
 */
public class NamespaceAccessInterceptor implements HandlerInterceptor {

    private final NamespaceAccessGuard guard;

    public NamespaceAccessInterceptor(NamespaceService namespaceService, ScopeSupplier scope,
                                      Predicate<String> routesExtensionsOpenToUsers) {
        this.guard = new NamespaceAccessGuard(namespaceService, scope, routesExtensionsOpenToUsers);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String refusal = guard.refusal(request.getMethod(), path(request), signedIn()).orElse(null);
        if (refusal == null) return true;
        response.sendError(HttpServletResponse.SC_FORBIDDEN, refusal);
        return false;
    }

    public static boolean isOpen(String method, String path) {
        return NamespaceAccessGuard.isOpen(method, path);
    }

    private static String path(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return path.isEmpty() ? "/" : path;
    }

    private static UserId signedIn() {
        return SecurityCurrentUserResolver.userIdOf(SecurityContextHolder.getContext().getAuthentication())
                .orElse(null);
    }
}
