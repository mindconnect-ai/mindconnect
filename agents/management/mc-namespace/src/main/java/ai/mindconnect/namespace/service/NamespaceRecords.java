package ai.mindconnect.namespace.service;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.common.NotFoundException;
import ai.mindconnect.namespace.domain.Actor;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.out.NamespaceRepository;
import ai.mindconnect.namespace.port.out.UserEmailResolver;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/** The namespace records, who a user is in them, and the per-namespace lock every change to one takes. */
final class NamespaceRecords {

    private final NamespaceRepository repository;
    private final Namespace defaultNamespace;
    private final Clock clock;
    private final UserEmailResolver userEmailResolver;
    private final String emailDomain;
    private final List<Email> defaultAdmins;
    private final ConcurrentHashMap<Namespace, Object> locks = new ConcurrentHashMap<>();

    NamespaceRecords(NamespaceRepository repository, Namespace defaultNamespace, Clock clock, UserEmailResolver userEmailResolver,
                     String emailDomain, List<Email> defaultAdmins) {
        this.repository = Objects.requireNonNull(repository, "namespaceRepository");
        this.defaultNamespace = Objects.requireNonNull(defaultNamespace, "defaultNamespace");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.userEmailResolver = Objects.requireNonNull(userEmailResolver, "userEmailResolver");
        String domain = emailDomain == null || emailDomain.isBlank()
                ? DefaultNamespaceService.DEFAULT_EMAIL_DOMAIN : emailDomain.strip();
        this.emailDomain = domain.startsWith("@") ? domain.substring(1) : domain;
        this.defaultAdmins = defaultAdmins == null ? List.of()
                : defaultAdmins.stream().filter(Objects::nonNull).toList();
    }

    NamespaceRepository repository() {
        return repository;
    }

    Namespace defaultNamespace() {
        return defaultNamespace;
    }

    Clock clock() {
        return clock;
    }

    String emailDomain() {
        return emailDomain;
    }

    List<Email> defaultAdmins() {
        return defaultAdmins;
    }

    boolean defaultIsOpen() {
        return defaultAdmins.isEmpty();
    }

    /**
     * The default namespace's record, created on first use with the admins the installation named.
     * A record that already exists gets the named admins it lacks: a record written while it was open
     * lists nobody, and closing the namespace would otherwise lock everyone out.
     */
    NamespaceDefinition defaultDefinition() {
        NamespaceDefinition stored = repository.findById(defaultNamespace).orElse(null);
        if (stored != null && stored.admins().containsAll(defaultAdmins)) return stored;
        synchronized (lockFor(defaultNamespace)) {
            NamespaceDefinition current = repository.findById(defaultNamespace).orElse(null);
            NamespaceDefinition wanted;
            if (current == null) {
                wanted = NamespaceDefinition.create(defaultNamespace, null, defaultAdmins, Instant.now(clock), null);
            } else {
                wanted = current;
                for (Email admin : defaultAdmins) wanted = wanted.withAdmin(admin);
                if (wanted == current) return current;
            }
            repository.save(wanted);
            return wanted;
        }
    }

    Optional<NamespaceDefinition> find(Namespace id) {
        if (defaultNamespace.equals(id)) return Optional.of(defaultDefinition());
        return repository.findById(id);
    }

    Actor actor(UserId user) {
        Objects.requireNonNull(user, "user");
        Email address = userEmailResolver.emailOf(user)
                .orElseGet(() -> Email.qualified(user.value(), emailDomain));
        return Actor.of(user, address);
    }

    /**
     * Membership, name and variable changes are read-modify-write on one record, and deleting drops it:
     * one at a time per namespace, in this process.
     */
    Object lockFor(Namespace id) {
        return locks.computeIfAbsent(id, n -> new Object());
    }

    /** Under the lock: applies {@code change} to the namespace {@code actor} shapes, and saves what changed. */
    NamespaceDefinition changeAsAdmin(Namespace id, UserId actor, String verb, UnaryOperator<NamespaceDefinition> change) {
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = adminOnly(id, actor, verb);
            NamespaceDefinition updated = change.apply(ns);
            if (updated != ns) repository.save(updated);
            return updated;
        }
    }

    /** Under the lock: the groups and grants {@code change} gives the namespace, saved where they changed. */
    NamespaceDefinition changeAccess(Namespace id, UnaryOperator<NamespaceDefinition> change) {
        synchronized (lockFor(id)) {
            NamespaceDefinition ns = find(id).orElseThrow(() -> NotFoundException.of("Namespace", id));
            NamespaceDefinition changed = change.apply(ns);
            NamespaceDefinition updated = ns.withGroups(changed.groups()).withGrants(changed.grants());
            if (!updated.equals(ns)) repository.save(updated);
            return updated;
        }
    }

    /** The namespace, when {@code actor} shapes it. */
    NamespaceDefinition adminOnly(Namespace id, UserId actor, String verb) {
        NamespaceDefinition ns = memberOnly(id, actor, verb);
        if (!ns.isAdmin(actor(actor))) {
            throw new IllegalArgumentException("Only an admin of '" + id.value() + "' may " + verb + " it");
        }
        return ns;
    }

    NamespaceDefinition memberOnly(Namespace id, UserId actor, String verb) {
        Objects.requireNonNull(actor, "actor");
        if (defaultNamespace.equals(id) && defaultIsOpen()) {
            throw new IllegalArgumentException("The default namespace '" + id + "' is open to everyone; there is nothing to " + verb);
        }
        NamespaceDefinition ns = find(id)
                .orElseThrow(() -> NotFoundException.of("Namespace", id));
        if (!ns.isMember(actor(actor))) {
            throw new IllegalArgumentException("'" + actor.value() + "' is not a member of '" + id + "'");
        }
        return ns;
    }
}
