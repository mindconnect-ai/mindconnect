package ai.mindconnect.namespace.port.in;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.namespace.port.out.UserEmailResolver;

/**
 * What the installation does with namespaces: creates them, invites people
 * into them in a role, and answers who may work where and as what.
 *
 * <p>The <em>default</em> namespace ({@code local} unless configured) is
 * special in one way: it is open to every signed-in user, who is an admin
 * there. It gets a record on first use, owned by nobody.
 *
 * <p>Who may do what follows {@link NamespaceRole}; deleting stays with the
 * creator alone. Everything here takes a {@link UserId}, because that is what
 * a request carries, and turns it into an {@link Actor} with the e-mail from
 * {@link UserEmailResolver} — the namespaces themselves list people by {@link Email}.
 *
 * <p>Deleting a namespace runs every {@link NamespacePurge} first; a purge that
 * fails keeps the record, so the deletion can be tried again.
 */
public interface NamespaceService {

    /** What an id may look like: safe as a directory name and as a path segment. */
    Pattern ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");

    /**
     * Ids no namespace may take: the URL prefixes, and the directories beside the namespaces' under the data
     * directory — the installation's {@code system}, the file task queue's {@code task-queue}, the code sandbox's
     * {@code code-exec}, the {@code tools} a server's tools work in outside a chat, and {@code home}, where
     * installations put their users. Only creating is refused: a namespace stored under one of them still loads.
     */
    Set<String> RESERVED = Set.of("system", "ns", "api", "admin", "v1", "task-queue", "home", "code-exec", "tools");

    /** A namespace and whether the call that asked for it is what brought it into being. */
    record Created(NamespaceDefinition namespace, boolean fresh) {
    }

    /** Whether the default namespace takes every signed-in user, because nobody was named. */
    boolean defaultIsOpen();

    /** The namespace every user may work in without being invited. */
    Namespace defaultNamespace();

    Optional<NamespaceDefinition> findNamespace(Namespace id);

    /** Every namespace of the installation — for an operator's overview, not for choosing where to work. */
    List<NamespaceDefinition> getNamespaces();

    /**
     * Who {@code user} is to a namespace: their id, and the address they are listed
     * under. An account whose provider gives no address — a single-user
     * installation with authentication off, for instance — is listed under its id
     * at the installation's domain, so that it can be in a namespace at all.
     */
    Actor actor(UserId user);

    /**
     * {@code raw} as an address here: a bare name gets the installation's domain.
     *
     * @throws IllegalArgumentException when the result is no e-mail address, such as {@code a@b@c}
     */
    Email address(String raw);

    /**
     * The namespaces {@code user} may work in: the default one first when it is
     * open or lists them, then the rest of their memberships. Empty means this
     * installation has not given them anywhere to work — nobody is put anywhere
     * by signing in.
     */
    List<NamespaceDefinition> forUser(UserId user);

    /**
     * The namespaces {@code user} may work in <em>under {@code brand}</em>: the
     * ones that belong to it. A brand's namespace carries its own id, and so
     * does what somebody created while working under it; {@code null} is the
     * installation itself, where the namespaces of no brand live.
     */
    List<NamespaceDefinition> forUser(UserId user, Namespace brand);

    /** Whether {@code user} may work in {@code id}: the default namespace, or one that lists them. */
    boolean canAccess(UserId user, Namespace id);

    /**
     * What {@code user} may do in {@code id}, or empty when they are not in it.
     * The default namespace makes every signed-in user an admin: it is the
     * installation's own, and it is where a single-user install works.
     */
    Optional<NamespaceRole> role(UserId user, Namespace id);

    /** Whether {@code user} shapes {@code id} — creates and changes what it holds, and who is in it. */
    boolean isAdmin(UserId user, Namespace id);

    /**
     * Creates an empty namespace, with {@code creator} as its only admin.
     *
     * @throws IllegalArgumentException when the id is malformed or taken
     */
    NamespaceDefinition create(String id, String displayName, UserId creator);

    /** The same, belonging to {@code brand} — what somebody working under a brand creates is the brand's. */
    NamespaceDefinition create(String id, String displayName, UserId creator, Namespace brand);

    /**
     * Creates an empty namespace whose admins are given rather than derived from
     * whoever is signing in — a brand's namespace from configuration, say. The
     * first of them is its creator, the one who may delete it.
     *
     * @throws IllegalArgumentException when the id is malformed or taken, or no admin is given
     */
    NamespaceDefinition create(String id, String displayName, List<Email> admins);

    /** The same, belonging to {@code brand} — a brand's own namespace carries its own id. */
    NamespaceDefinition create(String id, String displayName, List<Email> admins, Namespace brand);

    /**
     * The namespace {@code id}, created with {@code admins} when it does not
     * exist yet — what an installation's own namespaces are brought into being
     * with: a brand's from configuration, somebody's personal one on their first
     * request. Idempotent, and it never changes a namespace that is already
     * there: who is in it afterwards is the business of its admins, not of a
     * configuration file that somebody edited later.
     *
     * @return the namespace, and whether this call is what created it
     */
    Created ensure(String id, String displayName, List<Email> admins);

    /** The same, with the brand the new namespace would belong to. */
    Created ensure(String id, String displayName, List<Email> admins, Namespace brand);

    /**
     * Puts {@code entry} — an e-mail address, of somebody who need not have signed
     * in yet — into {@code id} in {@code role}. Admins invite.
     *
     * @throws ai.mindconnect.common.NotFoundException when the namespace does not exist
     * @throws IllegalArgumentException when it is the open default one, or {@code inviter} does not shape it
     */
    NamespaceDefinition invite(Namespace id, UserId inviter, Email entry, NamespaceRole role);

    /** Makes {@code entry} an admin of {@code id}. Admins promote. */
    NamespaceDefinition promote(Namespace id, UserId actor, Email entry);

    /** Makes {@code entry} a user of {@code id} again; the creator stays an admin. */
    NamespaceDefinition demote(Namespace id, UserId actor, Email entry);

    /**
     * Removes {@code entry} from {@code id}. An admin removes anyone, a user
     * themselves; the creator cannot be removed at all.
     */
    NamespaceDefinition removeMember(Namespace id, UserId actor, Email entry);

    /** {@code actor} leaves {@code id}; the creator cannot leave, only delete. */
    NamespaceDefinition leave(Namespace id, UserId actor);

    /**
     * Deletes {@code id} with everything in it. Only its creator may — an admin
     * they promoted shapes the namespace but does not throw it away; the default
     * namespace cannot be deleted at all, since it is where the installation
     * itself works.
     *
     * @throws ai.mindconnect.common.NotFoundException when the namespace does not exist
     * @throws IllegalArgumentException when it is the default one, or {@code actor} did not create it
     * @throws IllegalStateException    when a store could not purge its data — the record stays, try again
     */
    void delete(Namespace id, UserId actor);

    /** Adds the variable {@code name}, or replaces its value; admins only, merged under the namespace's lock. */
    NamespaceDefinition putVariable(Namespace id, UserId actor, String name, String value);

    /**
     * Removes the variable {@code name}. Admins only, and the right to remove is
     * checked before the name is looked at, so nobody learns which variables a
     * namespace holds by asking to remove them.
     *
     * @return the namespace afterwards, empty when it had no variable of that name
     */
    Optional<NamespaceDefinition> removeVariable(Namespace id, UserId actor, String name);

    /**
     * Saves the groups and grants {@code change} gives the namespace, under its lock; nothing else of what
     * {@code change} returns is taken. Who may is the caller's to ask — the access policy's
     * {@code MANAGE} on the namespace — so that an installation's admin and the system may too.
     *
     * @return the namespace afterwards
     * @throws ai.mindconnect.common.NotFoundException when the namespace does not exist
     */
    NamespaceDefinition changeAccess(Namespace id, UnaryOperator<NamespaceDefinition> change);
}
