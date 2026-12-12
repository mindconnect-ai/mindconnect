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
 * Namespaces screen: creating a namespace for a signed-in user — one they name, or one of their own offered per
 * brand — only for whom {@link NamespaceCreatorPolicy} lets create.
 */
public class PersonalNamespace {

    public static final String NOT_A_CREATOR = "Creating namespaces is not open to you here: whoever runs this"
            + " installation decides who may.";

    private static final Logger log = LoggerFactory.getLogger(PersonalNamespace.class);

    private final NamespaceService namespaceService;
    private final UserService userService;
    private final NamespaceCreatorPolicy namespaceCreatorPolicy;

    public PersonalNamespace(NamespaceService namespaceService, UserService userService, NamespaceCreatorPolicy namespaceCreatorPolicy) {
        this.namespaceService = Objects.requireNonNull(namespaceService, "namespaceService");
        this.userService = Objects.requireNonNull(userService, "userService");
        this.namespaceCreatorPolicy = Objects.requireNonNull(namespaceCreatorPolicy, "namespaceCreatorPolicy");
    }

    public boolean mayCreate(UserId user) {
        return namespaceCreatorPolicy.includes(user);
    }

    public NamespaceDefinition create(UserId user, String id, String displayName, Namespace brand) {
        if (!mayCreate(user)) {
            throw new IllegalArgumentException(NOT_A_CREATOR);
        }
        return namespaceService.create(id, displayName, user, brand);
    }

    public Optional<String> offer(UserId user, Namespace brand) {
        Objects.requireNonNull(user, "user");
        if (!mayCreate(user)) return Optional.empty();
        boolean listed = namespaceService.forUser(user).stream().anyMatch(ns -> !isOpenDefault(ns));
        if (!listed) return Optional.empty();
        String id = personalId(user, brand);
        if (id == null || namespaceService.findNamespace(new Namespace(id)).isPresent()) return Optional.empty();
        return Optional.of(id);
    }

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
