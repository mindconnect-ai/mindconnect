package ai.mindconnect.user.service;

import ai.mindconnect.user.port.in.UserService;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.user.domain.User;
import ai.mindconnect.user.port.out.UserRepository;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Objects;
import java.util.Optional;

/** The {@link UserService} of this module. */
public class DefaultUserService implements UserService {

    private final UserRepository userRepository;
    private final Clock clock;
    /** Every change of a record is read-modify-write of the whole document: one at a time per user, in this process. */
    private final Map<UserId, Object> locks = new ConcurrentHashMap<>();

    public DefaultUserService(UserRepository userRepository) {
        this(userRepository, Clock.systemUTC());
    }

    public DefaultUserService(UserRepository userRepository, Clock clock) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public User recordLogin(UserId id, String subject, String issuer, String displayName, String email) {
        Objects.requireNonNull(id, "id");
        synchronized (lockFor(id)) {
            return recordLoginLocked(id, subject, issuer, displayName, email);
        }
    }

    private User recordLoginLocked(UserId id, String subject, String issuer, String displayName, String email) {
        Instant now = clock.instant();
        User existing = userRepository.findById(id).orElse(null);
        if (existing == null) {
            User created = new User(id, subject, issuer, displayName, email, now, now);
            userRepository.save(created);
            return created;
        }
        User merged = new User(id,
                orElse(subject, existing.subject()),
                orElse(issuer, existing.issuer()),
                orElse(displayName, existing.displayName()),
                orElse(email, existing.email()),
                existing.createdAt(),
                existing.lastLoginAt(),
                existing.activeNamespace(),
                existing.environment(),
                existing.timeZone());
        boolean changed = !merged.equals(existing);
        boolean stale = existing.lastLoginAt() == null
                || Duration.between(existing.lastLoginAt(), now).compareTo(LOGIN_RESOLUTION) >= 0;
        if (!changed && !stale) {
            return existing;
        }
        User updated = new User(id, merged.subject(), merged.issuer(), merged.displayName(), merged.email(),
                merged.createdAt() != null ? merged.createdAt() : now, now, merged.activeNamespace(),
                merged.environment(), merged.timeZone());
        userRepository.save(updated);
        return updated;
    }

    @Override
    public Optional<User> find(UserId id) {
        return userRepository.findById(id);
    }

    @Override
    public List<User> all() {
        return userRepository.findAll();
    }

    @Override
    public void selectNamespace(UserId id, Namespace namespace) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(namespace, "namespace");
        synchronized (lockFor(id)) {
            User existing = userRepository.findById(id).orElse(null);
            if (existing == null) {
                Instant now = clock.instant();
                userRepository.save(new User(id, null, null, null, null, now, now, namespace.value()));
                return;
            }
            if (!namespace.value().equals(existing.activeNamespace())) {
                userRepository.save(existing.withActiveNamespace(namespace.value()));
            }
        }
    }

    @Override
    public Optional<Namespace> activeNamespace(UserId id) {
        return userRepository.findById(id).map(User::activeNamespace)
                .filter(value -> value != null && !value.isBlank())
                .map(Namespace::new);
    }

    /**
     * Replaces the variables {@code id} keeps for themselves with exactly
     * {@code environment} — every name with a value. A user the installation
     * has not seen sign in yet gets a record for it. Values go to the
     * repository in plain; an encrypting repository decorator makes them
     * {@code enc:} at rest.
     */
    public User setEnvironment(UserId id, Map<String, String> environment) {
        Objects.requireNonNull(id, "id");
        EnvVarResolver.requireValid(environment);
        synchronized (lockFor(id)) {
            return saveEnvironment(id, environment);
        }
    }

    @Override
    public User putVariable(UserId id, String name, String value) {
        Objects.requireNonNull(id, "id");
        EnvVarResolver.requireValid(name, value);
        synchronized (lockFor(id)) {
            Map<String, String> merged = new LinkedHashMap<>(environment(id));
            merged.put(name, value);
            return saveEnvironment(id, merged);
        }
    }

    @Override
    public boolean removeVariable(UserId id, String name) {
        Objects.requireNonNull(id, "id");
        synchronized (lockFor(id)) {
            Map<String, String> merged = new LinkedHashMap<>(environment(id));
            if (merged.remove(name) == null) return false;
            saveEnvironment(id, merged);
            return true;
        }
    }

    private User saveEnvironment(UserId id, Map<String, String> environment) {
        User existing = userRepository.findById(id).orElse(null);
        User updated = existing == null
                ? new User(id, null, null, null, null, clock.instant(), clock.instant(), null, environment)
                : existing.withEnvironment(environment);
        userRepository.save(updated);
        return updated;
    }

    @Override
    public Map<String, String> environment(UserId id) {
        return userRepository.findById(id).map(User::environment).orElse(Map.of());
    }

    @Override
    public User setTimeZone(UserId id, String timeZone) {
        Objects.requireNonNull(id, "id");
        String zone = timeZone == null || timeZone.isBlank() ? null : zoneId(timeZone);
        synchronized (lockFor(id)) {
            User existing = userRepository.findById(id).orElse(null);
            if (existing == null) {
                Instant now = clock.instant();
                User created = new User(id, null, null, null, null, now, now, null, null, zone);
                userRepository.save(created);
                return created;
            }
            if (Objects.equals(zone, existing.timeZone())) return existing;
            User updated = existing.withTimeZone(zone);
            userRepository.save(updated);
            return updated;
        }
    }

    @Override
    public Optional<String> adoptTimeZone(UserId id, String browserZone) {
        Objects.requireNonNull(id, "id");
        synchronized (lockFor(id)) {
            User existing = userRepository.findById(id).orElse(null);
            if (existing == null) return Optional.empty();
            if (existing.timeZone() != null) return Optional.of(existing.timeZone());
            String zone;
            try {
                zone = zoneId(browserZone);
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
            userRepository.save(existing.withTimeZone(zone));
            return Optional.of(zone);
        }
    }

    @Override
    public Optional<String> timeZone(UserId id) {
        return userRepository.findById(id).map(User::timeZone);
    }

    /** {@code value} as a zone id, normalised; refused with the reason when it is none. */
    static String zoneId(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A time zone is an id such as Europe/Zurich.");
        }
        try {
            return ZoneId.of(value.strip()).getId();
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("\"" + value.strip() + "\" is not a time zone. Use an id such as "
                    + "Europe/Zurich or America/New_York.");
        }
    }

    private Object lockFor(UserId id) {
        return locks.computeIfAbsent(id, k -> new Object());
    }

    private static String orElse(String value, String fallback) {
        return value != null && !value.isBlank() ? value : fallback;
    }
}
