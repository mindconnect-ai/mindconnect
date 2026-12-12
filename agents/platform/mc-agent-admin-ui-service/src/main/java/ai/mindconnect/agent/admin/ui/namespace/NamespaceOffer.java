package ai.mindconnect.agent.admin.ui.namespace;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.starter.namespace.HostNamespaceResolver;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Which namespaces a page may offer the signed-in user: their memberships, as far as the address the request came
 * in on serves them, and the one the request works in. The profile and the namespaces screen both offer them.
 *
 * @param scope the namespace the request works in
 * @param host  the host name in the address bar; null off a request
 */
public record NamespaceOffer(NamespaceService namespaceService, HostNamespaceResolver hostNamespaceResolver, ScopeSupplier scope,
                             Supplier<String> host) {

    /** The namespace the request works in. */
    public Namespace current() {
        return scope.namespace();
    }

    /** The caller's namespaces this address serves; a switch to any other is refused. */
    public List<NamespaceDefinition> servedFor(UserId me) {
        return hostNamespaceResolver.servedOf(host.get(), namespaceService.forUser(me), namespaceService);
    }

    /** Whether this address serves {@code namespace}: entered, the next request would otherwise drop it. */
    public boolean serves(Namespace namespace) {
        return hostNamespaceResolver.serves(host.get(), namespace, namespaceService);
    }

    /** The brand this address wears, as its namespace; empty off a request or without one. */
    public Optional<Namespace> brand() {
        String at = host.get();
        return at == null ? Optional.empty() : hostNamespaceResolver.namespaceOf(at);
    }

    /** Where somebody lands who leaves the namespace they work in: the address's own, else the default one. */
    public Namespace landing() {
        return brand().orElseGet(namespaceService::defaultNamespace);
    }
}
