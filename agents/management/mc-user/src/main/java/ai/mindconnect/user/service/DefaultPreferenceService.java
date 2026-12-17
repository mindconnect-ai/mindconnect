package ai.mindconnect.user.service;

import ai.mindconnect.user.port.in.NotificationService;
import ai.mindconnect.user.port.in.PreferenceService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.user.domain.Preferences;
import ai.mindconnect.user.port.out.PreferenceRepository;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The {@link PreferenceService} on a {@link PreferenceRepository}.
 *
 * <p>Written on every navigation — a folder opened, a view switched — so a
 * write that changes nothing writes nothing. The checks on scopes and keys
 * are also what keeps them safe as a file name.
 *
 * <p>Read-modify-write happens under a lock per user, as in
 * {@link NotificationService}.
 */
public class DefaultPreferenceService implements PreferenceService {

    private final PreferenceRepository preferenceRepository;
    private final Clock clock;
    private final Map<UserId, Object> locks = new ConcurrentHashMap<>();

    public DefaultPreferenceService(PreferenceRepository preferenceRepository) {
        this(preferenceRepository, Clock.systemUTC());
    }

    public DefaultPreferenceService(PreferenceRepository preferenceRepository, Clock clock) {
        this.preferenceRepository = Objects.requireNonNull(preferenceRepository, "preferenceRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Everything the scope remembers; empty when it remembers nothing. */
    @Override
    public Preferences get(UserId userId, String scope) {
        Objects.requireNonNull(userId, "userId");
        return preferenceRepository.findByUserIdAndScope(userId, checkScope(scope)).orElseGet(() -> Preferences.empty(userId, scope));
    }

    /** One value, if the scope has it. */
    @Override
    public Optional<String> get(UserId userId, String scope, String key) {
        return Optional.ofNullable(get(userId, scope).get(checkKey(key)));
    }

    /** Sets one value; {@code null} removes it. */
    @Override
    public Preferences put(UserId userId, String scope, String key, String value) {
        Map<String, String> change = new LinkedHashMap<>();
        change.put(checkKey(key), value);
        return merge(userId, scope, change);
    }

    /**
     * Sets several values at once — a folder and the mailbox it is in, which
     * mean nothing apart. A {@code null} value removes its key; keys not
     * named keep their value. Writes only when something changed.
     *
     * @throws IllegalArgumentException for a bad scope or key, a value over
     *         {@value #MAX_VALUE} characters, or a scope past {@value #MAX_KEYS} keys
     */
    @Override
    public Preferences merge(UserId userId, String scope, Map<String, String> change) {
        Objects.requireNonNull(userId, "userId");
        checkScope(scope);
        Objects.requireNonNull(change, "change");
        change.forEach((key, value) -> {
            checkKey(key);
            if (value != null && value.length() > MAX_VALUE) {
                throw new IllegalArgumentException("A preference value is at most " + MAX_VALUE
                        + " characters; " + key + " has " + value.length() + ".");
            }
        });
        synchronized (locks.computeIfAbsent(userId, id -> new Object())) {
            Preferences current = preferenceRepository.findByUserIdAndScope(userId, scope).orElseGet(() -> Preferences.empty(userId, scope));
            Map<String, String> next = new LinkedHashMap<>(current.values());
            change.forEach((key, value) -> {
                if (value == null) next.remove(key);
                else next.put(key, value);
            });
            if (next.equals(current.values())) {
                return current;
            }
            if (next.size() > MAX_KEYS) {
                throw new IllegalArgumentException("A preference scope holds at most " + MAX_KEYS + " keys.");
            }
            if (next.isEmpty()) {
                preferenceRepository.deleteByUserIdAndScope(userId, scope);
                return Preferences.empty(userId, scope);
            }
            Preferences saved = new Preferences(userId, scope, next, clock.instant());
            preferenceRepository.save(saved);
            return saved;
        }
    }

    /** Forgets the scope. */
    @Override
    public void clear(UserId userId, String scope) {
        Objects.requireNonNull(userId, "userId");
        synchronized (locks.computeIfAbsent(userId, id -> new Object())) {
            preferenceRepository.deleteByUserIdAndScope(userId, checkScope(scope));
        }
    }

    /** Every scope the user has something in — for an export, or a "forget everything". */
    @Override
    public List<Preferences> all(UserId userId) {
        Objects.requireNonNull(userId, "userId");
        return preferenceRepository.findByUser(userId);
    }

    private static String checkScope(String scope) {
        if (scope == null || !Preferences.SCOPE.matcher(scope).matches()) {
            throw new IllegalArgumentException("A preference scope is lower case letters, digits, '.', '-' "
                    + "or '_', at most 64 characters: " + scope);
        }
        return scope;
    }

    private static String checkKey(String key) {
        if (key == null || !Preferences.KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("A preference key is letters, digits, '.', '-' or '_', "
                    + "at most 64 characters: " + key);
        }
        return key;
    }
}
