package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/**
 * Chooses the namespace of a request and binds it, with the caller, to the
 * thread for the rest of the request — the one place a server turns "who is
 * calling what" into the {@link Scope} every store asks for.
 *
 * <p>The namespace comes, in this order, from the {@code /ns/{namespace}/}
 * prefix ({@link NamespacePathFilter}), the {@code X-Mindconnect-Namespace}
 * header, and otherwise — for the Admin UI only — the browser session's
 * selection ({@link NamespaceSelection}) or the namespace the user last chose
 * (kept on their {@code User} record, so the choice outlives the session and
 * a restart), and finally the installation's default namespace. A call to
 * the REST API or the Responses API ({@link #API_PREFIXES}) never looks at
 * the session or the remembered choice: it works where it says, else in the
 * default namespace. A namespace named on the
 * request that the caller may not work in is a {@code 403}; a stale session
 * selection is dropped and the default used. A request without a signed-in
 * user — the login page, a static resource — works in the default namespace.
 *
 * <p>Runs after Spring Security, so the authentication is known; a
 * {@link ScopeSupplier} that is not thread-bound (an embedder's fixed one)
 * has nothing to bind and the filter passes the request through.
 */
public class ScopeBindingFilter extends OncePerRequestFilter {

    /** The header an API client names the namespace in, when not using the path prefix. */
    public static final String HEADER = "X-Mindconnect-Namespace";

    private static final Logger log = LoggerFactory.getLogger(ScopeBindingFilter.class);

    private final ScopeSupplier scope;
    private final NamespaceService namespaceService;
    /** Where a user's last choice is kept; null when the host has no user records. */
    private final UserService userService;
    /** Which host stands for which namespace; never null, empty for an installation without brands. */
    private final HostNamespaces hosts;

    public ScopeBindingFilter(ScopeSupplier scope, NamespaceService namespaceService) {
        this(scope, namespaceService, null);
    }

    public ScopeBindingFilter(ScopeSupplier scope, NamespaceService namespaceService, UserService userService) {
        this(scope, namespaceService, userService, HostNamespaces.none());
    }

    public ScopeBindingFilter(ScopeSupplier scope, NamespaceService namespaceService, UserService userService,
                              HostNamespaces hosts) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = userService;
        this.hosts = hosts == null ? HostNamespaces.none() : hosts;
    }

    /** The REST API and the Responses API, in front of which no session and no remembered choice count. */
    public static final java.util.List<String> API_PREFIXES = java.util.List.of("/api/", "/v1/");

    /**
     * What has to work for somebody who is in no namespace here: the page that
     * tells them so, the way out, the way back in, and what those pages are made
     * of. None of it touches a namespace's data, so it runs in the default one
     * like any request without a user — refusing it would answer the question
     * "why can I not get in" with a blank error page, which is how this list
     * came to exist.
     */
    static final java.util.List<String> WITHOUT_A_NAMESPACE = java.util.List.of(
            "/no-access", "/admin/logout", "/logout", "/login", "/login.html", "/error",
            "/favicon.ico", "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/",
            "/webjars/", "/.well-known/");

    /**
     * A program's call, not a browser's: it works in the namespace it names, else in
     * the default one — never in the one the same user last chose in the Admin UI.
     */
    /** Whether this is one of the requests that must answer even to somebody in no namespace. */
    static boolean worksWithoutANamespace(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) {
            path = path.substring(context.length());
        }
        for (String open : WITHOUT_A_NAMESPACE) {
            if (path.equals(open) || path.startsWith(open.endsWith("/") ? open : open + "/")) return true;
        }
        return false;
    }

    static boolean isApi(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) path = path.substring(context.length());
        for (String prefix : API_PREFIXES) {
            if (path.startsWith(prefix)) return true;
        }
        return false;
    }

    /** The error page renders in the default namespace; a 403 or 400 from above must not repeat itself there. */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    /**
     * Where the scope a request was answered in is kept, for the dispatch back
     * into the servlet that finishes an async request (see {@link
     * #shouldNotFilterAsyncDispatch}).
     */
    static final String SCOPE_ATTRIBUTE = ScopeBindingFilter.class.getName() + ".scope";

    /**
     * An async request — an SSE stream ending, a {@code DeferredResult} set —
     * comes back through the servlet once more to be finished, on another
     * thread, and the interceptors run again there. Skipped here, that thread
     * had no scope: {@code NamespaceAccessInterceptor} threw "No scope is
     * bound", Tomcat aborted a response that was nearly done, and a chat that
     * had answered showed "The connection broke off". The async dispatch binds
     * the scope the request was answered in, unchanged — nothing is decided
     * again once the response is under way.
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!(scope instanceof ThreadBoundScopeSupplier bound)) {
            chain.doFilter(request, response);
            return;
        }
        if (isAsyncDispatch(request)) {
            Object answered = request.getAttribute(SCOPE_ATTRIBUTE);
            if (answered instanceof Scope was) {
                bindAndProceed(bound, was, request, response, chain);
            } else {
                chain.doFilter(request, response);
            }
            return;
        }
        UserId user = SecurityCurrentUserResolver.userIdOf(SecurityContextHolder.getContext().getAuthentication())
                .orElse(null);
        Optional<Namespace> named;
        try {
            named = named(request);
        } catch (IllegalArgumentException e) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
            return;
        }
        // The brand this address belongs to, if it belongs to one. Everything
        // reachable here belongs to it as well: its own namespace, and the
        // namespaces the people working under it created.
        Namespace brand = hosts.namespaceOf(request.getServerName()).orElse(null);
        Namespace fallback = brand != null ? brand : namespaceService.defaultNamespace();
        Namespace namespace;
        if (user == null) {
            namespace = fallback;
        } else if (named.isPresent()) {
            namespace = named.get();
            if (!servedHere(namespace, brand)) {
                log.debug("{} asked for namespace '{}', which this address does not serve",
                        user.value(), namespace.value());
                response.sendError(HttpServletResponse.SC_FORBIDDEN,
                        "This address does not serve namespace '" + namespace.value() + "'");
                return;
            }
            if (!namespaceService.canAccess(user, namespace)) {
                log.debug("{} may not work in namespace '{}'", user.value(), namespace.value());
                response.sendError(HttpServletResponse.SC_FORBIDDEN,
                        "You are not a member of namespace '" + namespace.value() + "'");
                return;
            }
        } else {
            namespace = isApi(request) ? fallback : chosen(request, user, brand).orElse(fallback);
            // An installation that named the admins of its default namespace
            // closed that one too, and a brand's namespace was never open.
            // Falling into either unchecked would let somebody this
            // installation lists nowhere work there — through the API, which
            // sees no onboarding and no error page.
            if (!namespaceService.canAccess(user, namespace) && !worksWithoutANamespace(request)) {
                log.debug("{} is in no namespace this address serves", user.value());
                response.sendError(HttpServletResponse.SC_FORBIDDEN,
                        "Your account is not in any namespace of this installation");
                return;
            }
        }
        response.setHeader(HEADER, namespace.value());
        Scope answered = Scope.of(namespace, user);
        request.setAttribute(SCOPE_ATTRIBUTE, answered);
        bindAndProceed(bound, answered, request, response, chain);
    }

    private static void bindAndProceed(ThreadBoundScopeSupplier bound, Scope answered, HttpServletRequest request,
                                       HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            bound.callIn(answered, () -> {
                chain.doFilter(request, response);
                return null;
            });
        } catch (ServletException | IOException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new ServletException(e);
        }
    }

    /**
     * The namespace the user chose: the session's selection when it is still
     * theirs to use, else the choice kept on their record — put into the
     * session too when there is one, so the record is read once per session,
     * not once per request. A choice they may no longer use is dropped.
     */
    private Optional<Namespace> chosen(HttpServletRequest request, UserId user, Namespace brand) {
        Optional<Namespace> selected = NamespaceSelection.selected(request);
        if (selected.isPresent()) {
            if (reachableHere(user, selected.get(), brand)) return selected;
            NamespaceSelection.clear(request);
        }
        if (userService == null) return Optional.empty();
        Optional<Namespace> remembered = userService.activeNamespace(user);
        if (remembered.isPresent() && reachableHere(user, remembered.get(), brand)) {
            NamespaceSelection.rememberIfSession(request, remembered.get());
            return remembered;
        }
        return Optional.empty();
    }

    /**
     * Whether {@code user} may work in {@code namespace} <em>here</em>: it has
     * to belong to this address's brand, so a choice made under another brand's
     * address does not carry over to this one.
     */
    private boolean reachableHere(UserId user, Namespace namespace, Namespace brand) {
        return servedHere(namespace, brand) && namespaceService.canAccess(user, namespace);
    }

    /**
     * Whether this address serves {@code namespace} at all.
     *
     * <p>Three answers, in this order. The namespace this address <em>is</em>
     * is always served here, whatever its record says — a record written before
     * brands existed must not leave a brand's own namespace unreachable at its
     * own address. A namespace some other address stands for is never served
     * here. Everything else is served where its brand is, and a namespace of no
     * brand where there is no brand.
     */
    private boolean servedHere(Namespace namespace, Namespace brand) {
        if (namespace.equals(brand)) return true;
        if (hosts.bound().contains(namespace)) return false;
        return namespaceService.find(namespace)
                .map(definition -> definition.belongsTo(brand))
                .orElseGet(() -> brand == null);
    }

    /** The namespace the request itself names: the path prefix, else the header. */
    static Optional<Namespace> named(HttpServletRequest request) {
        Object fromPath = request.getAttribute(NamespacePathFilter.ATTRIBUTE);
        if (fromPath instanceof Namespace ns) return Optional.of(ns);
        String header = request.getHeader(HEADER);
        if (header == null || header.isBlank()) return Optional.empty();
        String id = header.strip();
        if (!NamespaceService.ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Not a namespace: '" + id + "'");
        }
        return Optional.of(new Namespace(id));
    }
}
