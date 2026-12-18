package ai.mindconnect.agent.admin.ui.rest.web;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Admin UI namespaces: lets a plain member of the current namespace reach only the open routes
 * (chat, voice, own account, shell, extension routes opened to users); admins pass. The voice WebSockets
 * ({@code /chat/voice}, {@code /api/voice}) are listed for what they are, open to members; their handshakes
 * pass no interceptor, the scope binding admits members only.
 */
public class NamespaceAccessInterceptor implements HandlerInterceptor {

    static final List<String> OPEN_TO_NAMESPACE_USERS = List.of(
            "/chat", "/admin/sessions", "/admin/profile", "/admin/namespaces",
            "/admin/connections", "/admin/oauth", "/admin/user-tools", "/admin/notifications",
            "/admin/about", "/admin/stream", "/admin/tasks",
            "/api/sessions", "/api/users", "/api/directories", "/api/files", "/api/memories", "/api/voice",
            "GET /api/agents", "/v1/responses", "/v1/files",
            "/admin/logout", "/logout", "/login",
            "/no-access", "/error", "/favicon.ico",
            "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/", "/webjars/",
            "/.well-known/");

    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;
    private final Predicate<String> routesExtensionsOpenToUsers;

    public NamespaceAccessInterceptor(NamespaceService namespaceService, ScopeSupplier scope,
                                      Predicate<String> routesExtensionsOpenToUsers) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.routesExtensionsOpenToUsers = Objects.requireNonNull(routesExtensionsOpenToUsers, "userRoutes");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String path = path(request);
        if (isOpen(request.getMethod(), path)) return true;
        UserId user = signedIn();
        if (user == null) return true;
        Namespace namespace = scope.namespace();
        if (namespaceService.isAdmin(user, namespace)) return true;
        if (routesExtensionsOpenToUsers.test(path) && namespaceService.role(user, namespace).isPresent()) return true;
        response.sendError(HttpServletResponse.SC_FORBIDDEN,
                "Only an admin of '" + namespace.value() + "' may do that");
        return false;
    }

    public static boolean isOpen(String method, String path) {
        return path.equals("/") || OpenPathMatcher.matches(method, path, OPEN_TO_NAMESPACE_USERS);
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
