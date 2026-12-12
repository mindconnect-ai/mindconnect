package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.management.initialdata.NamespaceSeeding;
import java.util.Optional;
import java.util.function.Supplier;

import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.management.port.in.AccessManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.in.UserService;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Membership as the screens change it: inviting somebody by e-mail address in a
 * role, promoting, demoting, removing — each through the namespace's
 * {@link AccessManagement}, which the access policy checks and the audit hears —
 * leaving, deleting the namespace. On top of that, this keeps the users'
 * remembered choice honest — someone who loses a namespace must not keep it as
 * the one they work in, or their live streams would go on showing it.
 *
 * <p><strong>An address, not an account.</strong> A namespace lists e-mail
 * addresses, so somebody can be invited before they have ever signed in: the
 * first sign-in under that address finds the membership already there. That is
 * also why nothing here refuses an unknown address — there is nothing to look
 * up, and nothing to tell the caller about who else exists on this
 * installation.
 */
public class NamespaceMemberService {

    private final NamespaceService namespaceService;
    private final UserService userService;
    /** Where the members are changed: checked and audited as the access plugin says, where it is installed. */
    private final ManagementRuntime runtime;
    /** Told when a namespace is gone; absent on a host that seeds nothing. */
    private final Supplier<Optional<NamespaceSeeding>> seeding;

    public NamespaceMemberService(NamespaceService namespaceService, UserService userService, ManagementRuntime runtime,
                            Supplier<Optional<NamespaceSeeding>> seeding) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = Objects.requireNonNull(userService, "userService");
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.seeding = seeding;
    }

    /**
     * Puts {@code email} into {@code namespace} in {@code role}, as {@code inviter}, through the namespace's
     * {@link AccessManagement}.
     *
     * <p>Whether the caller manages the namespace is asked first, and a namespace that does not exist is
     * refused in the same words: otherwise anybody signed in could learn which namespaces exist, and who is
     * in them, by inviting.
     *
     * @return the address as it was listed
     * @throws IllegalArgumentException when {@code inviter} does not shape the namespace, the
     *                                  namespace is missing or the open default one, or the
     *                                  address is blank, malformed or already listed
     */
    public Email invite(Namespace namespace, UserId inviter, String email, NamespaceRole role) {
        Email address = address(email);
        AccessManagement access = access(namespace, inviter);
        if (managed(namespace, "invite into it", access::getMembers).containsKey(address)) {
            throw new IllegalArgumentException("'" + address + "' is already in '" + namespace.value() + "'");
        }
        managed(namespace, "invite into it", () -> {
            access.setMember(address, role);
            return address;
        });
        return address;
    }

    /** {@code actor} makes {@code entry} an admin of the namespace. */
    public void promote(Namespace namespace, UserId actor, String entry) {
        Email address = address(entry);
        managed(namespace, "promote", () -> {
            access(namespace, actor).setMember(address, NamespaceRole.ADMIN);
            return address;
        });
    }

    /** {@code actor} makes {@code entry} a user again; the creator stays an admin. */
    public void demote(Namespace namespace, UserId actor, String entry) {
        Email address = address(entry);
        managed(namespace, "demote", () -> {
            access(namespace, actor).setMember(address, NamespaceRole.USER);
            return address;
        });
    }

    /**
     * {@code actor} removes {@code entry}; that person's remembered choice moves on if it was this namespace. A
     * member removing themselves leaves, which takes no managing.
     */
    public void remove(Namespace namespace, UserId actor, String entry) {
        Email address = address(entry);
        if (address.equals(namespaceService.actor(actor).email())) {
            namespaceService.removeMember(namespace, actor, address);
        } else {
            managed(namespace, "remove a member", () -> {
                access(namespace, actor).deleteMember(address);
                return address;
            });
        }
        forget(namespace, Set.of(address));
    }

    /** {@code actor} leaves; the creator cannot, only delete. */
    public void leave(Namespace namespace, UserId actor) {
        namespaceService.leave(namespace, actor);
        forget(namespace, Set.of(namespaceService.actor(actor).email()));
    }

    /** Deletes the namespace with everything in it; every member's remembered choice moves on. */
    public void delete(Namespace namespace, UserId actor) {
        Set<Email> listed = namespaceService.findNamespace(namespace).map(NamespaceMemberService::everyone).orElse(Set.of());
        namespaceService.delete(namespace, actor);
        seeding.get().ifPresent(seeded -> seeded.deleted(namespace));
        forget(namespace, listed);
    }

    /** The members of {@code namespace} as {@code actor} may change them: checked by the access policy, audited. */
    private AccessManagement access(Namespace namespace, UserId actor) {
        return runtime.in(Scope.of(namespace, actor)).accessManagement();
    }

    /** {@code change}, refused in the same words whether the namespace is missing or not the caller's to shape. */
    private static <T> T managed(Namespace namespace, String what, Supplier<T> change) {
        try {
            return change.get();
        } catch (AccessDeniedException e) {
            throw new IllegalArgumentException("Only an admin of '" + namespace.value() + "' may " + what);
        }
    }

    /**
     * What the form typed, as an address: a bare name gets the installation's
     * domain ({@code mindconnect.email-domain}), so that a company where every
     * account is {@code <name>@company.example} can be invited by name.
     */
    private Email address(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Enter the e-mail address of the person to invite");
        }
        return namespaceService.address(email);
    }

    private static Set<Email> everyone(NamespaceDefinition ns) {
        Set<Email> all = new LinkedHashSet<>(ns.admins());
        all.addAll(ns.users());
        return all;
    }

    /**
     * Whoever is listed under {@code entries} and remembers {@code gone} as the
     * namespace they work in goes back to the default one. An address nobody has
     * signed in under yet has nothing to forget.
     *
     * <p>An account is matched through the same {@code actor} the namespace
     * service asks — so an account without a stored address, listed under its id
     * at the installation's domain, is found as well.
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
}
