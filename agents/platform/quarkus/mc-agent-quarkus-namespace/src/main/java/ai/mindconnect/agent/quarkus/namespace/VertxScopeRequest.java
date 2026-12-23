package ai.mindconnect.agent.quarkus.namespace;

import ai.mindconnect.agent.host.namespace.NamespaceChoice;
import ai.mindconnect.agent.host.namespace.ScopeRequest;
import ai.mindconnect.agent.scope.Namespace;
import io.vertx.core.net.HostAndPort;
import io.vertx.ext.web.RoutingContext;

import java.util.Optional;

/**
 * A Vert.x request as the choice of its namespace reads it; the choice is kept in the session. The
 * session is lazy, so reading the choice of a caller who never chose sets no cookie, and a choice
 * is only remembered where one was made before.
 */
record VertxScopeRequest(RoutingContext context) implements ScopeRequest, NamespaceChoice {

    @Override
    public String path() {
        return context.normalizedPath();
    }

    @Override
    public Optional<Namespace> namespaceOfPath() {
        return NamespacePathRoute.namespaceOfPath(context);
    }

    @Override
    public String header(String name) {
        return context.request().getHeader(name);
    }

    @Override
    public String serverName() {
        HostAndPort authority = context.request().authority();
        return authority == null ? null : authority.host();
    }

    @Override
    public NamespaceChoice choice() {
        return this;
    }

    @Override
    public Optional<Namespace> selected() {
        if (!hasSession()) return Optional.empty();
        String value = context.session().get(SESSION_KEY);
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(new Namespace(value));
    }

    @Override
    public void rememberIfSession(Namespace namespace) {
        if (hasSession()) context.session().put(SESSION_KEY, namespace.value());
    }

    @Override
    public void clear() {
        if (hasSession()) context.session().remove(SESSION_KEY);
    }

    /** Whether the caller came with a session, as opposed to the empty one every request starts with. */
    private boolean hasSession() {
        return context.request().getCookie(SESSION_COOKIE) != null;
    }

    /** The cookie Vert.x keeps a session's id in. */
    private static final String SESSION_COOKIE = "vertx-web.session";
}
