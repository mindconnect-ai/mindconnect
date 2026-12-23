package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.host.namespace.RequestScopeResolver;
import ai.mindconnect.namespace.port.in.HostNamespaceResolver;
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

/**
 * Binds the namespace {@link RequestScopeResolver} chooses for a request, with the caller, to the
 * thread for the rest of the request. A namespace the caller may not work in is a {@code 403}, a
 * malformed one a {@code 400}.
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
    public static final String HEADER = RequestScopeResolver.HEADER;

    private static final Logger log = LoggerFactory.getLogger(ScopeBindingFilter.class);

    private final ScopeSupplier scope;
    private final RequestScopeResolver resolver;
    /** The claim of the caller's token that lists their groups; null where none is configured. */
    private final TokenGroupClaim tokenGroupClaim;

    public ScopeBindingFilter(ScopeSupplier scope, NamespaceService namespaceService, UserService userService,
                              HostNamespaceResolver hostNamespaceResolver, TokenGroupClaim tokenGroupClaim) {
        this.scope = Objects.requireNonNull(scope, "scope");
        this.resolver = new RequestScopeResolver(namespaceService, userService, hostNamespaceResolver);
        this.tokenGroupClaim = tokenGroupClaim;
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
        RequestScopeResolver.Resolution resolution = resolver.resolve(new ServletScopeRequest(request), user);
        if (resolution instanceof RequestScopeResolver.Resolution.Refused refused) {
            response.sendError(refused.status(), refused.message());
            return;
        }
        Scope answered = ((RequestScopeResolver.Resolution.Resolved) resolution).scope();
        response.setHeader(HEADER, answered.namespace().value());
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
}
