package ai.mindconnect.agent.starter.namespace;

import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import ai.mindconnect.agent.host.namespace.NamespaceChoice;
import ai.mindconnect.agent.host.namespace.ScopeRequest;
import ai.mindconnect.agent.scope.Namespace;

/** A servlet request as the choice of its namespace reads it; the choice is kept in the HTTP session. */
record ServletScopeRequest(HttpServletRequest request) implements ScopeRequest, NamespaceChoice {

    @Override
    public String path() {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        return context != null && !context.isEmpty() && path.startsWith(context) ? path.substring(context.length()) : path;
    }

    @Override
    public Optional<Namespace> namespaceOfPath() {
        return request.getAttribute(NamespacePathFilter.ATTRIBUTE) instanceof Namespace namespace
                ? Optional.of(namespace) : Optional.empty();
    }

    @Override
    public String header(String name) {
        return request.getHeader(name);
    }

    @Override
    public String serverName() {
        return request.getServerName();
    }

    @Override
    public NamespaceChoice choice() {
        return this;
    }

    @Override
    public Optional<Namespace> selected() {
        return NamespaceSelection.selected(request);
    }

    @Override
    public void rememberIfSession(Namespace namespace) {
        NamespaceSelection.rememberIfSession(request, namespace);
    }

    @Override
    public void clear() {
        NamespaceSelection.clear(request);
    }
}
