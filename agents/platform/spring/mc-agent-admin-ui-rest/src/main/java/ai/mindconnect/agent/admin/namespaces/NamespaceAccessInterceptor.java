package ai.mindconnect.agent.admin.namespaces;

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
 * The net under the roles: a user of the namespace they are working in reaches
 * the chat and their own things, and nothing that shapes the namespace.
 *
 * <p><strong>It works from a list of what is open, not a list of what is
 * closed.</strong> A route nobody thought about is therefore an admin's — the
 * mistake that costs an afternoon rather than the one that hands a namespace
 * to whoever asks. The price is that a screen meant for users has to be named
 * here, and a test says so out loud.
 *
 * <p>This is a second line, not the authority: what a role may do is decided
 * where it is done. This catches the controller somebody adds without asking.
 *
 * <p>Beside the list, an extension's manifest can open a route to users
 * ({@code "roles": ["USER"]}): a member of the namespace passes there while
 * the extension is on in it — on its screens and on its REST API under
 * {@code /api/<id>/} alike, whether the call comes from the browser or with a
 * token. The manifest names the route, so the list does not have to — and a
 * user who is not in the namespace gets no further than before.
 *
 * <p>Admins pass untouched, and so does everything on an installation with no
 * namespace service at all.
 */
public class NamespaceAccessInterceptor implements HandlerInterceptor {

    /**
     * What a user of a namespace may reach. Prefixes, matched against the path
     * without the context path; an entry that starts with a method
     * ({@code "GET /api/agents"}) opens that method alone (see {@link OpenPathMatcher}):
     *
     * <ul>
     *   <li>the chat, its API and its stream — what they are here for;</li>
     *   <li>their own account: profile, tokens, their variables, and the
     *       namespaces screen, where they see who they work with and can leave;</li>
     *   <li>what the profile keeps for them alone: the accounts they attach
     *       (and the sign-in at a provider that attaches one), the tools they
     *       add to their own chats, and the notifications behind the bell.
     *       Each of these controllers acts on the caller's own records only —
     *       an id that is not theirs is answered like one that does not
     *       exist;</li>
     *   <li>the shell itself: the SPA, its assets, the About dialog, the live
     *       stream of their own events, signing out.</li>
     * </ul>
     *
     * <p>Of the REST API ({@code /api/**}, {@code /v1/**}) a user reaches what
     * chats over their own sessions, whether signed in or with a token: the
     * sessions, their own user stream, directories and files, what agents
     * remember about them, the Responses API and its files — each acting on the
     * caller's own records only — and reading the agents. Everything else there,
     * writing agents among it, is an admin's. An extension's own API
     * ({@code /api/<id>/**}) opens to users through its manifest, not through
     * this list.
     */
    static final List<String> OPEN = List.of(
            "/chat", "/admin/api/sessions",
            "/admin/profile", "/admin/api/profile",
            "/admin/namespaces", "/admin/api/namespaces",
            "/admin/api/connections", "/admin/oauth", "/admin/api/user-tools", "/admin/api/notifications",
            "/admin/api/about", "/admin/api/stream", "/admin/api/tasks",
            "/api/sessions", "/api/users", "/api/directories", "/api/files", "/api/memories",
            "GET /api/agents", "/v1/responses", "/v1/files",
            "/admin/logout", "/logout", "/login", "/index.html", "/login.html",
            "/no-access", "/error", "/favicon.ico",
            "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/", "/webjars/",
            "/.well-known/");

    private final NamespaceService namespaceService;
    private final ScopeSupplier scope;
    private final Predicate<String> userRoutes;

    /**
     * @param userRoutes whether a path is a route an extension that is on in
     *                   the current namespace opens to its users
     */
    public NamespaceAccessInterceptor(NamespaceService namespaceService, ScopeSupplier scope,
                                      Predicate<String> userRoutes) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.scope = Objects.requireNonNull(scope, "scope");
        this.userRoutes = Objects.requireNonNull(userRoutes, "userRoutes");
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
        if (userRoutes.test(path) && namespaceService.role(user, namespace).isPresent()) return true;
        response.sendError(HttpServletResponse.SC_FORBIDDEN,
                "Only an admin of '" + namespace.value() + "' may do that");
        return false;
    }

    static boolean isOpen(String method, String path) {
        return path.equals("/") || OpenPathMatcher.matches(method, path, OPEN);
    }

    private static String path(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        return path.isEmpty() ? "/" : path;
    }

    /**
     * The user this request runs as — a browser session, a bearer JWT or an API
     * token alike, which is the same answer the scope binding works from.
     */
    private static UserId signedIn() {
        return SecurityCurrentUserResolver.userIdOf(SecurityContextHolder.getContext().getAuthentication())
                .orElse(null);
    }
}
