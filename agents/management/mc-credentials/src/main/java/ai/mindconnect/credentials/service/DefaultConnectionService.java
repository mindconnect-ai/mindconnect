package ai.mindconnect.credentials.service;

import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.FormCreds;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.credentials.port.out.ConnectionRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** The {@link ConnectionService} of this module. */
public class DefaultConnectionService implements ConnectionService {

    private final ConnectionRepository connectionRepository;
    private final Clock clock;
    private final Map<UserId, Object> locks = new ConcurrentHashMap<>();

    public DefaultConnectionService(ConnectionRepository connectionRepository) {
        this(connectionRepository, Clock.systemUTC());
    }

    public DefaultConnectionService(ConnectionRepository connectionRepository, Clock clock) {
        this.connectionRepository = Objects.requireNonNull(connectionRepository, "connectionRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ── reading ─────────────────────────────────────────────────────────────

    @Override
    public List<Connection> of(UserId userId, String provider) {
        Objects.requireNonNull(userId, "userId");
        return connectionRepository.findByUser(userId).stream()
                .filter(c -> c.provider().equals(provider))
                .sorted(defaultFirst())
                .toList();
    }

    /** Everything {@code userId} has attached, grouped the same way. */
    public List<Connection> all(UserId userId) {
        return connectionRepository.findByUser(userId).stream()
                .sorted(Comparator.comparing(Connection::provider).thenComparing(defaultFirst()))
                .toList();
    }

    @Override
    public Optional<Connection> resolve(UserId userId, String provider, String key) {
        if (userId == null) return Optional.empty();
        List<Connection> candidates = of(userId, provider);
        if (key == null || key.isBlank()) {
            return candidates.stream().filter(Connection::isDefault).findFirst()
                    .or(() -> candidates.stream().findFirst());
        }
        return candidates.stream().filter(c -> c.key().equals(key.strip())).findFirst();
    }

    @Override
    public Optional<Connection> find(UserId userId, ConnectionId id) {
        return connectionRepository.findById(id).filter(c -> c.userId().equals(userId));
    }

    // ── writing ─────────────────────────────────────────────────────────────

    @Override
    public Connection add(UserId userId, String provider, String label,
                          Map<String, String> values, Set<String> secretFields) {
        Objects.requireNonNull(userId, "userId");
        synchronized (lockFor(userId)) {
            List<Connection> existing = of(userId, provider);
            Split split = Split.of(values, secretFields, Map.of());
            Connection created = Connection.of(userId, provider,
                            uniqueKey(existing, Connection.keyFrom(label)), clock.instant())
                    .label(label).credentials(split.credentials()).settings(split.settings())
                    .isDefault(existing.isEmpty()).build();
            connectionRepository.save(created);
            return created;
        }
    }

    @Override
    public Connection attach(UserId userId, String provider, String label,
                             UserCredentials credentials, Map<String, String> settings) {
        Objects.requireNonNull(userId, "userId");
        synchronized (lockFor(userId)) {
            List<Connection> existing = of(userId, provider);
            Connection created = Connection.of(userId, provider,
                            uniqueKey(existing, Connection.keyFrom(label)), clock.instant())
                    .label(label).credentials(credentials).settings(settings)
                    .isDefault(existing.isEmpty()).build();
            connectionRepository.save(created);
            return created;
        }
    }

    @Override
    public Connection replaceCredentials(ConnectionId id, UserCredentials credentials) {
        Connection owner = connectionRepository.findById(id).orElseThrow(() -> noSuch(id));
        synchronized (lockFor(owner.userId())) {
            Connection stored = connectionRepository.findById(id).orElseThrow(() -> noSuch(id));
            Connection refreshed = stored.withCredentials(credentials, clock.instant());
            connectionRepository.save(refreshed);
            return refreshed;
        }
    }

    @Override
    public Optional<Connection> update(UserId userId, ConnectionId id, String label,
                                       Map<String, String> values, Set<String> secretFields) {
        Objects.requireNonNull(userId, "userId");
        synchronized (lockFor(userId)) {
            return find(userId, id).map(stored -> {
                UserCredentials credentials;
                Map<String, String> settings;
                if (stored.credentials() == null || stored.credentials() instanceof FormCreds) {
                    Map<String, String> keep = stored.credentials() instanceof FormCreds form
                            ? form.secrets() : Map.of();
                    Split split = Split.of(values, secretFields, keep);
                    credentials = split.credentials();
                    settings = split.settings();
                } else {
                    credentials = stored.credentials();
                    settings = new LinkedHashMap<>(stored.settings());
                    settings.putAll(Split.of(values, secretFields, Map.of()).settings());
                }
                Connection updated = stored
                        .withValues(credentials, settings, clock.instant())
                        .withLabel(label == null || label.isBlank() ? stored.label() : label, clock.instant());
                connectionRepository.save(updated);
                return updated;
            });
        }
    }

    @Override
    public Optional<Connection> rename(UserId userId, ConnectionId id, String label) {
        Objects.requireNonNull(userId, "userId");
        if (label == null || label.isBlank()) return find(userId, id);
        synchronized (lockFor(userId)) {
            return find(userId, id).map(stored -> {
                Connection renamed = stored.withLabel(label.strip(), clock.instant());
                connectionRepository.save(renamed);
                return renamed;
            });
        }
    }

    @Override
    public boolean setDefault(UserId userId, ConnectionId id) {
        synchronized (lockFor(userId)) {
            Connection target = find(userId, id).orElse(null);
            if (target == null) return false;
            Instant now = clock.instant();
            for (Connection other : of(userId, target.provider())) {
                if (other.isDefault() && !other.id().equals(id)) {
                    connectionRepository.save(other.withDefault(false, now));
                }
            }
            connectionRepository.save(target.withDefault(true, now));
            return true;
        }
    }

    @Override
    public boolean remove(UserId userId, ConnectionId id) {
        synchronized (lockFor(userId)) {
            Connection target = find(userId, id).orElse(null);
            if (target == null) return false;
            connectionRepository.deleteById(id);
            if (target.isDefault()) {
                of(userId, target.provider()).stream().findFirst()
                        .ifPresent(next -> connectionRepository.save(next.withDefault(true, clock.instant())));
            }
            return true;
        }
    }

    @Override
    public void markUnusable(ConnectionId id, ConnectionState state, String detail) {
        connectionRepository.findById(id).ifPresent(owner -> {
            synchronized (lockFor(owner.userId())) {
                connectionRepository.findById(id).ifPresent(stored ->
                        connectionRepository.save(stored.withState(state, detail, clock.instant())));
            }
        });
    }

    @Override
    public void markUsable(ConnectionId id) {
        connectionRepository.findById(id).ifPresent(owner -> {
            synchronized (lockFor(owner.userId())) {
                connectionRepository.findById(id).filter(c -> !c.usable()).ifPresent(stored ->
                        connectionRepository.save(stored.withState(ConnectionState.CONNECTED, null, clock.instant())));
            }
        });
    }

    // ── internals ───────────────────────────────────────────────────────────

    /** The split of one form into the readable half and the secret half. */
    private record Split(Map<String, String> settings, UserCredentials credentials) {

        static Split of(Map<String, String> values, Set<String> secretFields, Map<String, String> keep) {
            Map<String, String> settings = new LinkedHashMap<>();
            Map<String, String> secrets = new LinkedHashMap<>(keep);
            if (values != null) {
                values.forEach((name, value) -> {
                    if (secretFields != null && secretFields.contains(name)) {
                        // Blank means "leave it": the form never shows a stored secret back.
                        if (value != null && !value.isBlank()) secrets.put(name, value);
                    } else if (value != null && !value.isBlank()) {
                        settings.put(name, value);
                    }
                });
            }
            return new Split(settings, secrets.isEmpty() ? null : FormCreds.of(secrets));
        }
    }

    /** {@code arbeit}, then {@code arbeit-2} — never an existing key. */
    private static String uniqueKey(List<Connection> existing, String wanted) {
        Set<String> taken = existing.stream().map(Connection::key).collect(java.util.stream.Collectors.toSet());
        if (!taken.contains(wanted)) return wanted;
        for (int n = 2; ; n++) {
            String candidate = wanted + "-" + n;
            if (!taken.contains(candidate)) return candidate;
        }
    }

    private static Comparator<Connection> defaultFirst() {
        return Comparator.comparing(Connection::isDefault).reversed()
                .thenComparing(Connection::label, String.CASE_INSENSITIVE_ORDER);
    }

    private static IllegalArgumentException noSuch(ConnectionId id) {
        return new IllegalArgumentException("No connection " + id.value());
    }

    private Object lockFor(UserId id) {
        return locks.computeIfAbsent(id, k -> new Object());
    }
}
