package ai.mindconnect.agent.host.namespace;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.port.in.HostNamespaceResolver;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;

/**
 * Chooses the namespace of a request — the one place a server turns "who is calling what" into the {@link Scope}
 * every store asks for, the same for every web framework.
 *
 * <p>The namespace comes, in this order, from the {@code /ns/{namespace}/} prefix, the
 * {@value #HEADER} header, for the Admin UI only the session's selection or the choice kept on the user's
 * record, and finally the default namespace. An API call ({@link #API_PREFIXES}) never looks at the session or
 * the remembered choice. A named namespace the caller may not work in is refused; a stale selection is dropped.
 */
public final class RequestScopeResolver {

    /** The header an API client names the namespace in, when not using the path prefix. */
    public static final String HEADER = "X-Mindconnect-Namespace";

    /** The REST API and the Responses API, in front of which no session and no remembered choice count. */
    public static final List<String> API_PREFIXES = List.of("/api/", "/v1/");

    /**
     * What has to work for somebody who is in no namespace here: the page that tells them so, the way out, the way
     * back in, and what those pages are made of. None of it touches a namespace's data, so it runs in the default
     * one; refusing it would answer "why can I not get in" with a blank error page.
     */
    public static final List<String> WITHOUT_A_NAMESPACE = List.of(
            "/no-access", "/admin/logout", "/logout", "/login", "/error",
            "/favicon.ico", "/css/", "/js/", "/sui/", "/sui-ext/", "/img/", "/branding/",
            "/webjars/", "/.well-known/");

    private static final Logger log = LoggerFactory.getLogger(RequestScopeResolver.class);

    private final NamespaceService namespaceService;
    /** Where a user's last choice is kept; null when the host has no user records. */
    private final UserService userService;
    private final HostNamespaceResolver hostNamespaceResolver;

    public RequestScopeResolver(NamespaceService namespaceService, UserService userService,
                                HostNamespaceResolver hostNamespaceResolver) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = userService;
        this.hostNamespaceResolver = hostNamespaceResolver == null ? HostNamespaceResolver.none() : hostNamespaceResolver;
    }

    /** The outcome for one request: the scope it works in, or why it is turned away. */
    public sealed interface Resolution {

        record Resolved(Scope scope) implements Resolution {
        }

        /** @param status the HTTP status that says it: 400 for a malformed name, 403 for a namespace not to enter */
        record Refused(int status, String message) implements Resolution {
        }
    }

    /** @param user the caller, null for an anonymous request, which works in the address's namespace */
    public Resolution resolve(ScopeRequest request, UserId user) {
        Optional<Namespace> named;
        try {
            named = named(request);
        } catch (IllegalArgumentException e) {
            return new Resolution.Refused(400, e.getMessage());
        }
        Namespace brand = hostNamespaceResolver.namespaceOf(request.serverName()).orElse(null);
        Namespace fallback = brand != null ? brand : namespaceService.defaultNamespace();
        if (user == null) {
            return new Resolution.Resolved(Scope.of(fallback, null));
        }
        if (named.isPresent()) {
            return named(request, user, named.get());
        }
        Namespace namespace = isApi(request.path()) ? fallback : chosen(request, user).orElse(fallback);
        // The fallback may be closed too (named default admins, a brand's namespace);
        // unchecked, the API, which sees no onboarding, would let anybody work there.
        if (!namespaceService.canAccess(user, namespace) && !worksWithoutANamespace(request.path())) {
            log.debug("{} is in no namespace this address serves", user.value());
            return new Resolution.Refused(403, "Your account is not in any namespace of this installation");
        }
        return new Resolution.Resolved(Scope.of(namespace, user));
    }

    private Resolution named(ScopeRequest request, UserId user, Namespace namespace) {
        if (!hostNamespaceResolver.serves(request.serverName(), namespace, namespaceService)) {
            log.debug("{} asked for namespace '{}', which this address does not serve", user.value(), namespace.value());
            return new Resolution.Refused(403, "This address does not serve namespace '" + namespace.value() + "'");
        }
        if (!namespaceService.canAccess(user, namespace)) {
            log.debug("{} may not work in namespace '{}'", user.value(), namespace.value());
            return new Resolution.Refused(403, "You are not a member of namespace '" + namespace.value() + "'");
        }
        return new Resolution.Resolved(Scope.of(namespace, user));
    }

    /**
     * A program's call, not a browser's: it works in the namespace it names, else in the default one — never in
     * the one the same user last chose in the Admin UI.
     */
    public static boolean isApi(String path) {
        return API_PREFIXES.stream().anyMatch(path::startsWith);
    }

    /** Whether this is one of the requests that must answer even to somebody in no namespace. */
    public static boolean worksWithoutANamespace(String path) {
        for (String open : WITHOUT_A_NAMESPACE) {
            if (path.equals(open) || path.startsWith(open.endsWith("/") ? open : open + "/")) return true;
        }
        return false;
    }

    /** The namespace the request itself names: the path prefix, else the header. */
    public static Optional<Namespace> named(ScopeRequest request) {
        Optional<Namespace> fromPath = request.namespaceOfPath();
        if (fromPath.isPresent()) return fromPath;
        String header = request.header(HEADER);
        if (header == null || header.isBlank()) return Optional.empty();
        String id = header.strip();
        if (!NamespaceService.ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Not a namespace: '" + id + "'");
        }
        return Optional.of(new Namespace(id));
    }

    /**
     * The session's selection, else the choice kept on the user's record, copied into the session so the record
     * is read once per session, not per request.
     */
    private Optional<Namespace> chosen(ScopeRequest request, UserId user) {
        NamespaceChoice choice = request.choice();
        Optional<Namespace> selected = choice.selected();
        if (selected.isPresent()) {
            if (reachableHere(request, user, selected.get())) return selected;
            choice.clear();
        }
        if (userService == null) return Optional.empty();
        Optional<Namespace> remembered = userService.activeNamespace(user);
        if (remembered.isPresent() && reachableHere(request, user, remembered.get())) {
            choice.rememberIfSession(remembered.get());
            return remembered;
        }
        return Optional.empty();
    }

    /**
     * Whether {@code user} may work in {@code namespace} <em>here</em>: it has to belong to this address's brand,
     * so a choice made under another brand's address does not carry over to this one.
     */
    private boolean reachableHere(ScopeRequest request, UserId user, Namespace namespace) {
        return hostNamespaceResolver.serves(request.serverName(), namespace, namespaceService)
                && namespaceService.canAccess(user, namespace);
    }
}
