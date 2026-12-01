package ai.mindconnect.agent.starter.namespace;

import ai.mindconnect.agent.scope.Namespace;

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
public interface HostNamespaces {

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

    /** No host binds a namespace: what an installation without brands does. */
    static HostNamespaces none() {
        return host -> Optional.empty();
    }
}
