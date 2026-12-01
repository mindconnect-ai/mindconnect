package ai.mindconnect.namespace.service;

import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.domain.NamespaceRole;
import ai.mindconnect.namespace.port.out.NamespacePurge;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.namespace.port.out.UserEmails;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** The {@link NamespaceService} of this module. */
public class DefaultNamespaceService implements NamespaceService {

    private final NamespaceRepository namespaceRepository;
    private final Namespace defaultNamespace;
    private final Clock clock;
    private final List<NamespacePurge> purges;
    private final UserEmails emails;
    private final String emailDomain;
    private final List<Email> defaultAdmins;
    private final java.util.concurrent.ConcurrentHashMap<Namespace, Object> locks = new java.util.concurrent.ConcurrentHashMap<>();

    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace) {
        this(namespaceRepository, defaultNamespace, Clock.systemUTC());
    }

    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock) {
        this(namespaceRepository, defaultNamespace, clock, List.of());
    }

    /** @param purges what each store does with a deleted namespace's data; may be empty */
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock,
                            List<NamespacePurge> purges) {
        this(namespaceRepository, defaultNamespace, clock, purges, UserEmails.none(), DEFAULT_EMAIL_DOMAIN);
    }

    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock,
                            List<NamespacePurge> purges, UserEmails emails, String emailDomain) {
        this(namespaceRepository, defaultNamespace, clock, purges, emails, emailDomain, List.of());
    }

    /**
     * @param emails      how a user id becomes the address namespaces list people under
     * @param emailDomain what a bare name becomes an address with — the domain of the
     *                    installation, used for an account whose provider gives no
     *                    address at all and for an invitation written as a name
     */
    public DefaultNamespaceService(NamespaceRepository namespaceRepository, Namespace defaultNamespace, Clock clock,
                            List<NamespacePurge> purges, UserEmails emails, String emailDomain,
                            List<Email> defaultAdmins) {
        this.namespaceRepository = Objects.requireNonNull(namespaceRepository, "namespaceRepository");
        this.defaultNamespace = Objects.requireNonNull(defaultNamespace, "defaultNamespace");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.purges = List.copyOf(Objects.requireNonNull(purges, "purges"));
        this.emails = Objects.requireNonNull(emails, "emails");
        String domain = emailDomain == null || emailDomain.isBlank() ? DEFAULT_EMAIL_DOMAIN : emailDomain.strip();
        this.emailDomain = domain.startsWith("@") ? domain.substring(1) : domain;
        this.defaultAdmins = defaultAdmins == null ? List.of()
                : defaultAdmins.stream().filter(Objects::nonNull).toList();
    }

    /**
     * Who shapes the default namespace. **Empty means it is open to every
     * signed-in user, who is an admin there** — that is what a single-user
     * installation, the dev mode and every test rely on. Naming anybody closes
     * it: from then on the default namespace is a namespace like any other, and
     * somebody the installation has not listed is in nothing (see
     * {@link #role}).
     */
    public List<Email> defaultAdmins() {
        return defaultAdmins;
    }

    @Override
    public boolean defaultIsOpen() {
        return defaultAdmins.isEmpty();
    }

    /** The domain a bare name gets when the installation configures none. */
    public static final String DEFAULT_EMAIL_DOMAIN = "local";

    /** What a bare name becomes an address with here. */
    public String emailDomain() {
        return emailDomain;
    }

    @Override
    public Namespace defaultNamespace() {
        return defaultNamespace;
    }

    /**
     * The default namespace's record, created on first use — with the admins the
     * installation named, if it named any. A record that already exists gets the
     * named admins it lacks: one written while the default namespace was still
     * open (by 0.8.2, or before {@code namespace-admins} was set) lists nobody,
     * and closing the namespace would otherwise lock everyone out, the named
     * admins included.
     */
    public NamespaceDefinition defaultDefinition() {
        NamespaceDefinition stored = namespaceRepository.findById(defaultNamespace).orElse(null);
        if (stored != null && stored.admins().containsAll(defaultAdmins)) return stored;
        synchronized (lockFor(defaultNamespace)) {
            NamespaceDefinition current = namespaceRepository.findById(defaultNamespace).orElse(null);
            NamespaceDefinition wanted;
            if (current == null) {
                wanted = NamespaceDefinition.create(defaultNamespace, null, defaultAdmins, Instant.now(clock), null);
            } else {
                wanted = current;
                for (Email admin : defaultAdmins) wanted = wanted.withAdmin(admin);
                if (wanted == current) return current;
            }
            namespaceRepository.save(wanted);
            return wanted;
        }
    }

    @Override
    public Optional<NamespaceDefinition> find(Namespace id) {
        if (defaultNamespace.equals(id)) return Optional.of(defaultDefinition());
        return namespaceRepository.findById(id);
    }

    @Override
    public List<NamespaceDefinition> all() {
        defaultDefinition();
        return namespaceRepository.findAll();
    }

    @Override
    public Actor actor(UserId user) {
        Objects.requireNonNull(user, "user");
        Email address = emails.emailOf(user)
                .orElseGet(() -> Email.qualified(user.value(), emailDomain));
        return Actor.of(user, address);
    }

    @Override
    public Email address(String raw) {
        return Email.qualified(raw, emailDomain);
    }

    @Override
    public List<NamespaceDefinition> forUser(UserId user) {
        List<NamespaceDefinition> out = new ArrayList<>();
        if (canAccess(user, defaultNamespace)) out.add(defaultDefinition());
        for (NamespaceDefinition ns : namespaceRepository.findFor(actor(user))) {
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
        if (defaultNamespace.equals(id) && defaultIsOpen()) return Optional.of(NamespaceRole.ADMIN);
        Actor who = actor(user);
        return find(id).flatMap(ns -> ns.role(who));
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
        if (defaultNamespace.equals(namespace) || namespaceRepository.findById(namespace).isPresent()) {
            throw new IllegalArgumentException("Namespace '" + value + "' already exists");
        }
        String label = displayName == null || displayName.isBlank() ? null : displayName.strip();
        NamespaceDefinition created = NamespaceDefinition.create(namespace, label, admins, Instant.now(clock), brand);
        if (created.admins().isEmpty()) {
            throw new IllegalArgumentException("A namespace needs at least one admin");
        }
        if (!namespaceRepository.insert(created)) {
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
        Optional<NamespaceDefinition> existing = find(namespace);
        if (existing.isPresent()) return new Created(existing.get(), false);
        try {
            return new Created(create(id, displayName, admins, brand), true);
        } catch (IllegalArgumentException e) {
            // Somebody else inserted it between the two calls — two requests of
            // the same brand arriving together. Theirs is as good as ours.
            return new Created(find(namespace).orElseThrow(() -> e), false);
        }
    }

    @Override
    public NamespaceDefinition invite(Namespace id, UserId inviter, Email entry, NamespaceRole role) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(role, "role");
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = adminOnly(id, inviter, "invite into");
            NamespaceDefinition updated = ns.with(entry, role);
            if (updated != ns) namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public NamespaceDefinition promote(Namespace id, UserId actor, Email entry) {
        Objects.requireNonNull(entry, "entry");
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = adminOnly(id, actor, "promote in");
            NamespaceDefinition updated = ns.withAdmin(entry);
            if (updated != ns) namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public NamespaceDefinition demote(Namespace id, UserId actor, Email entry) {
        Objects.requireNonNull(entry, "entry");
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = adminOnly(id, actor, "demote in");
            NamespaceDefinition updated = ns.demote(entry);
            if (updated != ns) namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public NamespaceDefinition removeMember(Namespace id, UserId actor, Email entry) {
        Objects.requireNonNull(entry, "entry");
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = memberOnly(id, actor, "change");
            Actor who = actor(actor);
            if (!ns.isAdmin(who) && !who.matches(entry)) {
                throw new IllegalArgumentException("Only an admin of '" + id.value() + "' removes other members");
            }
            NamespaceDefinition updated = ns.without(entry);
            if (updated != ns) namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public NamespaceDefinition leave(Namespace id, UserId actor) {
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = memberOnly(id, actor, "leave");
            Email mine = ns.entryOf(actor(actor)).orElseThrow(
                    () -> new IllegalArgumentException("'" + actor.value() + "' is not a member of '" + id + "'"));
            NamespaceDefinition updated = ns.without(mine);
            if (updated != ns) namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public void delete(Namespace id, UserId actor) {
        // Under the namespace's lock like every other write: a variable or member change that
        // read the record before would otherwise save it back after the record was dropped,
        // and the namespace would return. A write waiting here reads again and finds nothing.
        if (defaultNamespace.equals(id)) {
            throw new IllegalArgumentException("The default namespace '" + id + "' belongs to the installation"
                    + " and cannot be deleted");
        }
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = memberOnly(id, actor, "delete");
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
            namespaceRepository.deleteById(id);
        }
    }

    public NamespaceDefinition rename(Namespace id, UserId actor, String displayName) {
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = adminOnly(id, actor, "rename");
            NamespaceDefinition updated = ns.withDisplayName(displayName == null || displayName.isBlank() ? null : displayName.strip());
            namespaceRepository.save(updated);
            return updated;
        }
    }

    /**
     * Replaces the variables of {@code id} with exactly {@code environment} —
     * every name with a value; the caller has already merged an edit into the
     * full set. Admins set them: they are the namespace's shared secrets, and
     * whoever shapes the namespace works with them anyway. Values go to the
     * repository as given; an encrypting repository decorator makes them
     * {@code enc:} at rest.
     */
    public NamespaceDefinition setEnvironment(Namespace id, UserId actor, Map<String, String> environment) {
        EnvVarResolver.requireValid(environment);
        synchronized (lockFor(id)) {
            NamespaceDefinition updated = variablesOf(id, actor).withEnvironment(environment);
            namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public NamespaceDefinition putVariable(Namespace id, UserId actor, String name, String value) {
        EnvVarResolver.requireValid(name, value);
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = variablesOf(id, actor);
            Map<String, String> merged = new LinkedHashMap<>(ns.environment());
            merged.put(name, value);
            NamespaceDefinition updated = ns.withEnvironment(merged);
            namespaceRepository.save(updated);
            return updated;
        }
    }

    @Override
    public Optional<NamespaceDefinition> removeVariable(Namespace id, UserId actor, String name) {
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = variablesOf(id, actor);
            Map<String, String> merged = new LinkedHashMap<>(ns.environment());
            if (merged.remove(name) == null) return Optional.empty();
            NamespaceDefinition updated = ns.withEnvironment(merged);
            namespaceRepository.save(updated);
            return Optional.of(updated);
        }
    }

    /**
     * The namespace, when {@code actor} may set its variables. The default
     * namespace is refused: nobody created it and everyone works there, so it has
     * no variables of its own and a {@code ${VAR}} there means the server's
     * environment.
     */
    private NamespaceDefinition variablesOf(Namespace id, UserId actor) {
        if (defaultNamespace.equals(id) && defaultIsOpen()) {
            throw new IllegalArgumentException("The default namespace '" + id + "' has no variables of its own"
                    + " — everyone works there, so set them in the server's environment");
        }
        return adminOnly(id, actor, "set the variables of");
    }

    /**
     * Membership, name and variable changes are read-modify-write on one record, and deleting drops it:
     * one at a time per namespace, in this process.
     */
    private Object lockFor(Namespace id) {
        return locks.computeIfAbsent(id, n -> new Object());
    }

    /** The namespace, when {@code actor} shapes it. */
    private NamespaceDefinition adminOnly(Namespace id, UserId actor, String verb) {
        NamespaceDefinition ns = memberOnly(id, actor, verb);
        if (!ns.isAdmin(actor(actor))) {
            throw new IllegalArgumentException("Only an admin of '" + id.value() + "' may " + verb + " it");
        }
        return ns;
    }

    private NamespaceDefinition memberOnly(Namespace id, UserId actor, String verb) {
        Objects.requireNonNull(actor, "actor");
        if (defaultNamespace.equals(id) && defaultIsOpen()) {
            throw new IllegalArgumentException("The default namespace '" + id + "' is open to everyone; there is nothing to " + verb);
        }
        NamespaceDefinition ns = find(id)
                .orElseThrow(() -> new IllegalArgumentException("No namespace '" + id + "'"));
        if (!ns.isMember(actor(actor))) {
            throw new IllegalArgumentException("'" + actor.value() + "' is not a member of '" + id + "'");
        }
        return ns;
    }
}
