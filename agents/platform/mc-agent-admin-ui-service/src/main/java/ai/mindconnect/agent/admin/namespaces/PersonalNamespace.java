package ai.mindconnect.agent.admin.namespaces;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.namespace.domain.Email;
import ai.mindconnect.namespace.domain.NamespaceDefinition;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.user.port.in.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * A namespace of their own for somebody who already works somewhere, offered
 * per brand and created only when they ask for it.
 *
 * <p>Offered only to somebody the installation lets create namespaces
 * ({@link NamespaceCreatorPolicy}), and of them to somebody listed in at least one namespace — the open
 * default namespace is not a listing — who has none of their own under this brand yet.
 * Somebody in no namespace is offered nothing: their own would be a membership
 * nobody granted. A name that is taken, by a brand or by anybody else's
 * namespace, is left alone rather than fought over: then there is no offer.
 */
public class PersonalNamespace {

    private static final Logger log = LoggerFactory.getLogger(PersonalNamespace.class);

    private final NamespaceService namespaceService;
    private final UserService userService;
    private final NamespaceCreatorPolicy namespaceCreatorPolicy;

    public PersonalNamespace(NamespaceService namespaceService, UserService userService, NamespaceCreatorPolicy namespaceCreatorPolicy) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = Objects.requireNonNull(userService, "userService");
        this.namespaceCreatorPolicy = Objects.requireNonNull(namespaceCreatorPolicy, "namespaceCreatorPolicy");
    }

    /** Whether {@code user} may create namespaces at all, their own or any other: see {@link NamespaceCreatorPolicy}. */
    public boolean mayCreate(UserId user) {
        return namespaceCreatorPolicy.includes(user);
    }

    /** The id {@code user} may create as their own under {@code brand} ({@code null}: no brand), or empty. */
    public Optional<String> offer(UserId user, Namespace brand) {
        Objects.requireNonNull(user, "user");
        if (!mayCreate(user)) return Optional.empty();
        boolean listed = namespaceService.forUser(user).stream().anyMatch(ns -> !isOpenDefault(ns));
        if (!listed) return Optional.empty();
        String id = personalId(user, brand);
        if (id == null || namespaceService.findNamespace(new Namespace(id)).isPresent()) return Optional.empty();
        return Optional.of(id);
    }

    /**
     * Creates what {@link #offer} names: the id from their user id, their
     * address as its admin, belonging to {@code brand}. Empty when there is no
     * offer for them (any more).
     */
    public Optional<NamespaceDefinition> create(UserId user, Namespace brand) {
        Optional<String> offered = offer(user, brand);
        if (offered.isEmpty()) return Optional.empty();
        String id = offered.get();
        Email mine = namespaceService.actor(user).email();
        String label = userService.findUser(user).map(stored -> stored.label()).orElse(user.value());
        NamespaceService.Created personal = namespaceService.ensure(id, label, List.of(mine), brand);
        if (!personal.fresh()) return Optional.empty();
        log.info("Namespace '{}' created for {} under brand {}", id, user.value(),
                brand == null ? "-" : brand.value());
        return Optional.of(personal.namespace());
    }

    private boolean isOpenDefault(NamespaceDefinition ns) {
        return ns.id().equals(namespaceService.defaultNamespace()) && namespaceService.defaultIsOpen();
    }

    /**
     * A user id as a namespace id: lower-case, anything else an underscore, and
     * nothing that a namespace may not be called. Null when what is left could
     * not be one.
     *
     * <p>Under a brand the brand's id goes in front, because the same person
     * working under two brands has a namespace of their own in each — and each
     * of them is only ever offered under its own brand's addresses.
     */
    static String personalId(UserId user, Namespace brand) {
        String name = brand == null ? user.value() : brand.value() + "_" + user.value();
        String raw = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        while (raw.startsWith("_") || raw.startsWith("-")) {
            raw = raw.substring(1);
        }
        String id = raw.length() > 64 ? raw.substring(0, 64) : raw;
        if (id.isEmpty() || NamespaceService.RESERVED.contains(id) || !NamespaceService.ID.matcher(id).matches()) {
            return null;
        }
        return id;
    }
}
