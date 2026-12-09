package ai.mindconnect.namespace.service;

import ai.mindconnect.common.TestOnly;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.namespace.port.out.UserEmails;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Keeps the rules of {@link NamespaceService} over a repository, changing one namespace at a time per process. */
public class DefaultNamespaceService implements NamespaceService {

    private final NamespaceRecords records;
    private final NamespaceMembership membership;
    private final NamespaceVariables variables;
    private final List<NamespacePurge> purges;
    private final NamespaceGrants grants;

    @TestOnly
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace) {
        this(namespaceRepository, defaultNamespace, Clock.systemUTC());
    }

    @TestOnly
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock) {
        this(namespaceRepository, defaultNamespace, clock, List.of());
    }

    /** @param purges what each store does with a deleted namespace's data; may be empty */
    @TestOnly
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock,
                            List<NamespacePurge> purges) {
        this(namespaceRepository, defaultNamespace, clock, purges, UserEmails.none(), DEFAULT_EMAIL_DOMAIN, List.of());
    }

    /** Everybody may create namespaces, as before an installation listed who may. */
    @TestOnly
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock,
                            List<NamespacePurge> purges, UserEmails emails, String emailDomain,
                            List<Email> defaultAdmins) {
        this(namespaceRepository, defaultNamespace, clock, purges, emails, emailDomain,
                NamespaceGrants.of().withDefaultAdmins(defaultAdmins).withEveryoneCreating(true));
    }

    /**
     * @param emails      how a user id becomes the address namespaces list people under
     * @param emailDomain what a bare name becomes an address with — the domain of the
     *                    installation, used for an account whose provider gives no
     *                    address at all and for an invitation written as a name
     * @param grants      who shapes the default namespace and who may create namespaces
     */
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock,
                            List<NamespacePurge> purges, UserEmails emails, String emailDomain,
                            NamespaceGrants grants) {
        this.records = new NamespaceRecords(namespaceRepository, defaultNamespace, clock, emails, emailDomain,
                grants.defaultAdmins());
        this.membership = new NamespaceMembership(records);
        this.variables = new NamespaceVariables(records);
        this.purges = List.copyOf(Objects.requireNonNull(purges, "purges"));
        this.grants = grants;
    }

    /**
     * Who shapes the default namespace; empty means it is open to every
     * signed-in user, who is an admin there.
     */
    public List<Email> defaultAdmins() {
        return records.defaultAdmins();
    }

    @Override
    public boolean defaultIsOpen() {
        return records.defaultIsOpen();
    }

    /** The domain a bare name gets when the installation configures none. */
    public static final String DEFAULT_EMAIL_DOMAIN = "local";

    /** What a bare name becomes an address with here. */
    public String emailDomain() {
        return records.emailDomain();
    }

    @Override
    public Namespace defaultNamespace() {
        return records.defaultNamespace();
    }

    /** The default namespace's record, created on first use with the admins the installation named. */
    public NamespaceDefinition defaultDefinition() {
        return records.defaultDefinition();
    }

    @Override
    public Optional<NamespaceDefinition> findNamespace(Namespace id) {
        return records.find(id);
    }

    @Override
    public List<NamespaceDefinition> getNamespaces() {
        records.defaultDefinition();
        return records.repository().findAll();
    }

    @Override
    public Actor actor(UserId user) {
        return records.actor(user);
    }

    @Override
    public Email address(String raw) {
        Email address = Email.qualified(raw, records.emailDomain());
        // Checked here and not in Email itself: addresses already stored, odd or not, stay readable.
        if (!Email.isAddress(address.value())) {
            throw new IllegalArgumentException("'" + raw.strip() + "' is not an e-mail address");
        }
        return address;
    }

    @Override
    public List<NamespaceDefinition> forUser(UserId user) {
        List<NamespaceDefinition> out = new ArrayList<>();
        Namespace defaultNamespace = records.defaultNamespace();
        if (canAccess(user, defaultNamespace)) out.add(records.defaultDefinition());
        for (NamespaceDefinition ns : records.repository().findFor(actor(user))) {
            if (!ns.id().equals(defaultNamespace)) out.add(ns);
        }
        return out;
    }

    @Override
    public List<NamespaceDefinition> forUser(UserId user, Namespace brand) {
        return forUser(user).stream().filter(ns -> ns.belongsTo(brand)).toList();
    }

    @Override
    public boolean canAccess(UserId user, Namespace id) {
        return role(user, id).isPresent();
    }

    @Override
    public Optional<NamespaceRole> role(UserId user, Namespace id) {
        if (records.defaultNamespace().equals(id) && defaultIsOpen()) return Optional.of(NamespaceRole.ADMIN);
        Actor who = actor(user);
        return findNamespace(id).flatMap(ns -> ns.role(who));
    }

    @Override
    public boolean isAdmin(UserId user, Namespace id) {
        return role(user, id).filter(NamespaceRole.ADMIN::equals).isPresent();
    }

    @Override
    public NamespaceDefinition create(String id, String displayName, UserId creator) {
        return create(id, displayName, creator, null);
    }

    @Override
    public boolean mayCreate(UserId user) {
        return grants.mayCreate(actor(user).email());
    }

    @Override
    public NamespaceDefinition create(String id, String displayName, UserId creator, Namespace brand) {
        Objects.requireNonNull(creator, "creator");
        return insert(id, displayName, List.of(actor(creator).email()), brand);
    }

    @Override
    public NamespaceDefinition create(String id, String displayName, List<Email> admins) {
        return create(id, displayName, admins, null);
    }

    @Override
    public NamespaceDefinition create(String id, String displayName, List<Email> admins, Namespace brand) {
        if (admins == null || admins.isEmpty()) {
            throw new IllegalArgumentException("A namespace needs at least one admin");
        }
        return insert(id, displayName, admins, brand);
    }

    private NamespaceDefinition insert(String id, String displayName, List<Email> admins, Namespace brand) {
        String value = id == null ? "" : id.strip();
        if (!ID.matcher(value).matches()) {
            throw new IllegalArgumentException("A namespace id is 1–64 lower-case letters, digits, '-' or '_', got '" + id + "'");
        }
        if (RESERVED.contains(value)) {
            throw new IllegalArgumentException("'" + value + "' is reserved; pick another id");
        }
        Namespace namespace = new Namespace(value);
        if (records.defaultNamespace().equals(namespace) || records.repository().findById(namespace).isPresent()) {
            throw new IllegalArgumentException("Namespace '" + value + "' already exists");
        }
        String label = displayName == null || displayName.isBlank() ? null : displayName.strip();
        NamespaceDefinition created = NamespaceDefinition.create(namespace, label, admins,
                Instant.now(records.clock()), brand);
        if (created.admins().isEmpty()) {
            throw new IllegalArgumentException("A namespace needs at least one admin");
        }
        if (!records.repository().insert(created)) {
            throw new IllegalArgumentException("Namespace '" + value + "' already exists");
        }
        return created;
    }

    @Override
    public Created ensure(String id, String displayName, List<Email> admins) {
        return ensure(id, displayName, admins, null);
    }

    @Override
    public Created ensure(String id, String displayName, List<Email> admins, Namespace brand) {
        Namespace namespace = new Namespace(id == null ? "" : id.strip());
        Optional<NamespaceDefinition> existing = findNamespace(namespace);
        if (existing.isPresent()) return new Created(existing.get(), false);
        try {
            return new Created(create(id, displayName, admins, brand), true);
        } catch (IllegalArgumentException e) {
            // Somebody else inserted it between the two calls — two requests of
            // the same brand arriving together. Theirs is as good as ours.
            return new Created(findNamespace(namespace).orElseThrow(() -> e), false);
        }
    }

    @Override
    public NamespaceDefinition invite(Namespace id, UserId inviter, Email entry, NamespaceRole role) {
        return membership.invite(id, inviter, entry, role);
    }

    @Override
    public NamespaceDefinition promote(Namespace id, UserId actor, Email entry) {
        return membership.promote(id, actor, entry);
    }

    @Override
    public NamespaceDefinition demote(Namespace id, UserId actor, Email entry) {
        return membership.demote(id, actor, entry);
    }

    @Override
    public NamespaceDefinition removeMember(Namespace id, UserId actor, Email entry) {
        return membership.removeMember(id, actor, entry);
    }

    @Override
    public NamespaceDefinition leave(Namespace id, UserId actor) {
        return membership.leave(id, actor);
    }

    @Override
    public void delete(Namespace id, UserId actor) {
        // Under the namespace's lock like every other write: a variable or member change that
        // read the record before would otherwise save it back after the record was dropped,
        // and the namespace would return. A write waiting here reads again and finds nothing.
        if (records.defaultNamespace().equals(id)) {
            throw new IllegalArgumentException("The default namespace '" + id + "' belongs to the installation"
                    + " and cannot be deleted");
        }
        synchronized (records.lockFor(id)) {
            NamespaceDefinition ns = records.memberOnly(id, actor, "delete");
            if (!ns.isCreator(actor(actor))) {
                throw new IllegalArgumentException("Only the creator deletes '" + id.value() + "'");
            }
            for (NamespacePurge purge : purges) {
                try {
                    purge.purge(id);
                } catch (RuntimeException e) {
                    throw new IllegalStateException("Could not remove the data of '" + id + "': " + e.getMessage(), e);
                }
            }
            records.repository().deleteById(id);
        }
    }

    @TestOnly
    public NamespaceDefinition rename(Namespace id, UserId actor, String displayName) {
        synchronized (records.lockFor(id)) {
            NamespaceDefinition ns = records.adminOnly(id, actor, "rename");
            NamespaceDefinition updated = ns.withDisplayName(displayName == null || displayName.isBlank() ? null : displayName.strip());
            records.repository().save(updated);
            return updated;
        }
    }

    /** Replaces the variables of {@code id} with exactly {@code environment}; the caller has merged an edit into the full set. */
    @TestOnly
    public NamespaceDefinition setEnvironment(Namespace id, UserId actor, Map<String, String> environment) {
        return variables.setEnvironment(id, actor, environment);
    }

    @Override
    public NamespaceDefinition putVariable(Namespace id, UserId actor, String name, String value) {
        return variables.put(id, actor, name, value);
    }

    @Override
    public Optional<NamespaceDefinition> removeVariable(Namespace id, UserId actor, String name) {
        return variables.remove(id, actor, name);
    }
}
