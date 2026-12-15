package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.namespace.port.in.HostNamespaceResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.TokenGroupAttribute;
import ai.mindconnect.agent.api.rest.controller.ApiVersionController;
import ai.mindconnect.agent.security.SecurityCurrentUserResolver;
import ai.mindconnect.agent.security.TokenGroupClaim;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.user.port.in.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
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
 * prefix, the {@code X-Mindconnect-Namespace} header, for the Admin UI only the
 * session's selection or the choice kept on the user's record, and finally the
 * default namespace. An API call ({@link #API_PREFIXES}) never looks at the
 * session or the remembered choice. A named namespace the caller may not work
 * in is a {@code 403}; a stale selection is dropped.
 *
 * <p>The scope is made here and nowhere else from a request: namespace and
 * caller, and with a {@link TokenGroupClaim} the groups of the caller's verified
 * token ({@link TokenGroupAttribute}), which travel with the scope into the
 * turns the request starts. Nothing the client sends — a header, a parameter —
 * becomes an attribute of the scope.
 *
 * <p>A {@link ScopeSupplier} that is not thread-bound has nothing to bind and
 * the filter passes the request through.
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
    private final HostNamespaceResolver hostNamespaceResolver;
    /** The claim of the caller's token that lists their groups; null where none is configured. */
    private final TokenGroupClaim tokenGroupClaim;

    public ScopeBindingFilter(ScopeSupplier scope, NamespaceService namespaceService, UserService userService,
                              HostNamespaceResolver hostNamespaceResolver, TokenGroupClaim tokenGroupClaim) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = userService;
        this.hostNamespaceResolver = hostNamespaceResolver == null ? HostNamespaceResolver.none() : hostNamespaceResolver;
        this.tokenGroupClaim = tokenGroupClaim;
    }

    /** The REST API and the Responses API, in front of which no session and no remembered choice count. */
    public static final java.util.List<String> API_PREFIXES = java.util.List.of("/api/", "/v1/");

    /**
     * What has to work for somebody who is in no namespace here: the page that
     * tells them so, the way out, the way back in, and what those pages are made
     * of. None of it touches a namespace's data, so it runs in the default one;
     * refusing it would answer "why can I not get in" with a blank error page.
     */
    static final java.util.List<String> WITHOUT_A_NAMESPACE = java.util.List.of(
            "/no-access", "/admin/logout", "/logout", "/login", "/error",
            "/favicon.ico", "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/",
            "/webjars/", "/.well-known/");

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

    /**
     * A program's call, not a browser's: it works in the namespace it names, else in
     * the default one — never in the one the same user last chose in the Admin UI.
     */
    static boolean isApi(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        if (context != null && !context.isEmpty() && path.startsWith(context)) path = path.substring(context.length());
        for (String prefix : API_PREFIXES) {
            if (path.startsWith(prefix)) return true;
        }
        return false;
    }

    /** The version is for anybody and reads nothing of a namespace: no scope, no namespace told back in a header. */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return ApiVersionController.answers(request);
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
     * The async dispatch binds the scope the request was answered in, unchanged;
     * unbound, its interceptors fail on a nearly finished response.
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
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        UserId user = SecurityCurrentUserResolver.userIdOf(authentication).orElse(null);
        if (user == null && isSignedIn(authentication)) {
            // A sign-in is somebody: without a user name the request would work as nobody, unnoticed.
            log.warn("Refused a sign-in that carries no user name ({})", authentication.getClass().getSimpleName());
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Your sign-in carries no user name");
            return;
        }
        Optional<Namespace> named;
        try {
            named = named(request);
        } catch (IllegalArgumentException e) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
            return;
        }
        Namespace brand = hostNamespaceResolver.namespaceOf(request.getServerName()).orElse(null);
        Namespace fallback = brand != null ? brand : namespaceService.defaultNamespace();
        Namespace namespace;
        if (user == null) {
            namespace = fallback;
        } else if (named.isPresent()) {
            namespace = named.get();
            if (!hostNamespaceResolver.serves(request.getServerName(), namespace, namespaceService)) {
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
            namespace = isApi(request) ? fallback : chosen(request, user).orElse(fallback);
            // The fallback may be closed too (named default admins, a brand's namespace);
            // unchecked, the API, which sees no onboarding, would let anybody work there.
            if (!namespaceService.canAccess(user, namespace) && !worksWithoutANamespace(request)) {
                log.debug("{} is in no namespace this address serves", user.value());
                response.sendError(HttpServletResponse.SC_FORBIDDEN,
                        "Your account is not in any namespace of this installation");
                return;
            }
        }
        response.setHeader(HEADER, namespace.value());
        Scope answered = Scope.of(namespace, user);
        if (user != null && tokenGroupClaim != null) {
            answered = TokenGroupAttribute.carry(answered, tokenGroupClaim.namesOf(authentication));
        }
        request.setAttribute(SCOPE_ATTRIBUTE, answered);
        bindAndProceed(bound, answered, request, response, chain);
    }

    /** Somebody signed in, as opposed to nobody: anonymous requests have no user and need none. */
    private static boolean isSignedIn(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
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
     * The session's selection, else the choice kept on the user's record, copied
     * into the session so the record is read once per session, not per request.
     */
    private Optional<Namespace> chosen(HttpServletRequest request, UserId user) {
        Optional<Namespace> selected = NamespaceSelection.selected(request);
        if (selected.isPresent()) {
            if (reachableHere(request, user, selected.get())) return selected;
            NamespaceSelection.clear(request);
        }
        if (userService == null) return Optional.empty();
        Optional<Namespace> remembered = userService.activeNamespace(user);
        if (remembered.isPresent() && reachableHere(request, user, remembered.get())) {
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
    private boolean reachableHere(HttpServletRequest request, UserId user, Namespace namespace) {
        return hostNamespaceResolver.serves(request.getServerName(), namespace, namespaceService)
                && namespaceService.canAccess(user, namespace);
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
