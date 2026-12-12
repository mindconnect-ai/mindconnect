package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.port.in.NamespaceService;

import ai.mindconnect.namespace.domain.NamespaceDefinition;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The namespace a host name stands for, when a host stands for one.
 *
 * <p>A brand ({@code mindconnect.branding.switch}) may have a namespace of its
 * own; then <strong>the address bar decides where the work happens</strong>:
 * everything under that host is that namespace, and <strong>away from that
 * address it does not exist</strong>, otherwise the work of one brand would
 * show up under another brand's name. A brand that is only a name and a logo
 * binds nothing, and there the user's own choice decides.
 */
@FunctionalInterface
public interface HostNamespaceResolver {

    /**
     * The namespace {@code host} stands for, or empty when it stands for none.
     *
     * @param host the host name of the request — no port, no path; null off a request
     */
    Optional<Namespace> namespaceOf(String host);

    /**
     * Every namespace some host stands for. A namespace in here is reachable
     * under its own address and nowhere else; everything not in here is
     * wherever its members take it.
     */
    default Set<Namespace> bound() {
        return Set.of();
    }

    /**
     * Whether {@code host} serves {@code namespace} at all: the namespace it stands for, whatever
     * that one's record says, so an older record cannot make it unreachable at its own address;
     * else one of the same brand's, and never one another host stands for.
     *
     * @param host the host name of the request; null off a request
     */
    default boolean serves(String host, Namespace namespace, NamespaceService namespaceService) {
        Namespace brand = namespaceOf(host).orElse(null);
        if (namespace.equals(brand)) return true;
        if (bound().contains(namespace)) return false;
        return namespaceService.findNamespace(namespace)
                .map(definition -> definition.belongsTo(brand))
                .orElseGet(() -> brand == null);
    }

    /**
     * Of {@code namespaces}, those {@code host} {@link #serves}: what a page under that address may
     * offer to switch to, since a switch to any other is refused.
     *
     * @param host the host name of the request; null off a request
     */
    default List<NamespaceDefinition> servedOf(String host, List<NamespaceDefinition> namespaces,
                                               NamespaceService namespaceService) {
        return namespaces.stream().filter(ns -> serves(host, ns.id(), namespaceService)).toList();
    }

    /** No host binds a namespace: what an installation without brands does. */
    static HostNamespaceResolver none() {
        return host -> Optional.empty();
    }
}
