package ai.mindconnect.namespace.service;

import ai.mindconnect.namespace.domain.Email;

import java.util.List;
import java.util.Objects;

/**
 * What the installation itself grants, from its configuration rather than from a namespace: who
 * shapes the default namespace, and who may create namespaces of their own.
 *
 * @param defaultAdmins   who shapes the default namespace; empty leaves it open to every signed-in user
 * @param creators        who may create namespaces
 * @param everyoneCreates whether every signed-in user may, whoever {@code creators} lists
 */
public record NamespaceGrants(List<Email> defaultAdmins, List<Email> creators, boolean everyoneCreates) {

    public NamespaceGrants {
        defaultAdmins = defaultAdmins == null ? List.of() : defaultAdmins.stream().filter(Objects::nonNull).toList();
        creators = creators == null ? List.of() : creators.stream().filter(Objects::nonNull).toList();
    }

    /** Nobody named: the default namespace open, and nobody creating namespaces. */
    public static NamespaceGrants of() {
        return new NamespaceGrants(List.of(), List.of(), false);
    }

    public NamespaceGrants withDefaultAdmins(List<Email> admins) {
        return new NamespaceGrants(admins, creators, everyoneCreates);
    }

    public NamespaceGrants withCreators(List<Email> listed) {
        return new NamespaceGrants(defaultAdmins, listed, everyoneCreates);
    }

    public NamespaceGrants withEveryoneCreating(boolean everyone) {
        return new NamespaceGrants(defaultAdmins, creators, everyone);
    }

    /** Whether somebody listed under {@code address} may create a namespace. */
    boolean mayCreate(Email address) {
        return everyoneCreates || creators.contains(address);
    }
}
