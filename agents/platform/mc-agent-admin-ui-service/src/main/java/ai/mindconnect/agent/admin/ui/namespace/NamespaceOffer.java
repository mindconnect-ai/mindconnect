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
 * Profile, namespaces screen and header switcher: which namespaces a page may offer the user under
 * the address of the request.
 */
public record NamespaceOffer(NamespaceService namespaceService, HostNamespaceResolver hostNamespaceResolver, ScopeSupplier scope,
                             Supplier<String> host) {

    public Namespace current() {
        return scope.namespace();
    }

    public List<NamespaceDefinition> servedFor(UserId me) {
        return hostNamespaceResolver.servedOf(host.get(), namespaceService.forUser(me), namespaceService);
    }

    public boolean serves(Namespace namespace) {
        return hostNamespaceResolver.serves(host.get(), namespace, namespaceService);
    }

    public Optional<Namespace> brand() {
        String at = host.get();
        return at == null ? Optional.empty() : hostNamespaceResolver.namespaceOf(at);
    }

    public Namespace landing() {
        return brand().orElseGet(namespaceService::defaultNamespace);
    }
}
