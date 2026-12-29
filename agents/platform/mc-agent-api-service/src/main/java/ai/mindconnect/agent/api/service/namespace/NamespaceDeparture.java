package ai.mindconnect.agent.api.service.namespace;

import java.util.LinkedHashSet;
import java.util.Set;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;

/**
 * Somebody loses a namespace — by leaving it, by being removed, or because it is deleted — and must not keep
 * it as the one they work in: their requests and live streams would go on in a namespace they are no longer
 * in. The one place that moves the remembered choice on, for the screens and the REST API alike.
 */
public final class NamespaceDeparture {

    private final NamespaceService namespaceService;
    private final UserService userService;

    public NamespaceDeparture(NamespaceService namespaceService, UserService userService) {
        this.namespaceService = namespaceService;
        this.userService = userService;
    }

    /** {@code actor} leaves; the creator cannot, only delete. */
    public void leave(Namespace namespace, UserId actor) {
        namespaceService.leave(namespace, actor);
        forget(namespace, Set.of(namespaceService.actor(actor).email()));
    }

    /** Deletes the namespace with everything in it; every member's remembered choice moves on. */
    public void delete(Namespace namespace, UserId actor) {
        Set<Email> listed = namespaceService.findNamespace(namespace).map(NamespaceDeparture::everyone).orElse(Set.of());
        namespaceService.delete(namespace, actor);
        forget(namespace, listed);
    }

    /**
     * Whoever is listed under {@code entries} and remembers {@code gone} as the namespace they work in goes
     * back to the default one. An address nobody has signed in under yet has nothing to forget.
     *
     * <p>An account is matched through the same {@code actor} the namespace service asks — so an account
     * without a stored address, listed under its id at the installation's domain, is found as well.
     */
    public void forget(Namespace gone, Set<Email> entries) {
        if (entries.isEmpty()) return;
        for (User user : userService.getUsers()) {
            if (!entries.contains(namespaceService.actor(user.id()).email())) continue;
            if (userService.activeNamespace(user.id()).filter(gone::equals).isPresent()) {
                userService.selectNamespace(user.id(), namespaceService.defaultNamespace());
            }
        }
    }

    private static Set<Email> everyone(NamespaceDefinition namespace) {
        Set<Email> all = new LinkedHashSet<>(namespace.admins());
        all.addAll(namespace.users());
        return all;
    }
}
