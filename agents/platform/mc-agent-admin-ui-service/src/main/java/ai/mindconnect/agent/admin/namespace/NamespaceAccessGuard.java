package ai.mindconnect.agent.admin.namespace;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.namespace.port.in.NamespaceService;

/**
 * Admin UI namespaces: lets a plain member of the current namespace reach only the open routes
 * (chat, voice, own account, shell, extension routes opened to users); admins pass. The voice WebSockets
 * ({@code /chat/voice}, {@code /api/voice}) are listed for what they are, open to members.
 */
public final class NamespaceAccessGuard {

    public static final List<String> OPEN_TO_NAMESPACE_USERS = List.of(
            "/chat", "/admin/sessions", "/admin/profile", "/admin/namespaces",
            "/admin/connections", "/admin/oauth", "/admin/user-tools", "/admin/notifications",
            "/admin/about", "/admin/stream", "/admin/tasks",
            "/api/sessions", "/api/users", "/api/directories", "/api/files", "/api/memories", "/api/voice",
            "GET /api/agents", "/v1/responses", "/v1/files",
            "/admin/logout", "/logout", "/login",
            "/shell/account", "/shell/stream", "/shell/sign-in", "/shell/sign-out",
            "/no-access", "/error", "/favicon.ico",
            "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/", "/webjars/",
            "/.well-known/");

    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;
    private final Predicate<String> routesExtensionsOpenToUsers;

    public NamespaceAccessGuard(NamespaceService namespaceService, ScopeSupplier scope,
                                Predicate<String> routesExtensionsOpenToUsers) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.routesExtensionsOpenToUsers = Objects.requireNonNull(routesExtensionsOpenToUsers, "userRoutes");
    }

    /**
     * Why {@code user} may not call {@code method path} in the namespace of the bound scope; empty when they may.
     *
     * @param path the path inside the application
     * @param user the signed-in caller, null for nobody, whom the sign-in turns away, not this guard
     */
    public Optional<String> refusal(String method, String path, UserId user) {
        if (isOpen(method, path) || user == null) return Optional.empty();
        Namespace namespace = scope.namespace();
        if (namespaceService.isAdmin(user, namespace)) return Optional.empty();
        if (routesExtensionsOpenToUsers.test(path) && namespaceService.role(user, namespace).isPresent()) {
            return Optional.empty();
        }
        return Optional.of("Only an admin of '" + namespace.value() + "' may do that");
    }

    public static boolean isOpen(String method, String path) {
        return path.equals("/") || OpenPathMatcher.matches(method, path, OPEN_TO_NAMESPACE_USERS);
    }
}
