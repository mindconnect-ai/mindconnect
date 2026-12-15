package ai.mindconnect.credentials.service;

import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.FormCreds;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.user.port.in.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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

/**
 * Keeps the rules of {@link ConnectionService} over a repository, changing a user's connections under a lock per
 * user; what the installed tools ask for and how they test comes from its {@link ConnectionTools}.
 */
public class DefaultConnectionService implements ConnectionService {

    private static final Logger log = LoggerFactory.getLogger(DefaultConnectionService.class);

    private final ConnectionRepository connectionRepository;
    private final Clock clock;
    private final ConnectionTools tools;
    private final Map<UserId, Object> locks = new ConcurrentHashMap<>();

    /** Without tools: nothing is asked for, nothing can be tested. */
    public DefaultConnectionService(ConnectionRepository connectionRepository) {
        this(connectionRepository, Clock.systemUTC(), ConnectionTools.NONE);
    }

    public DefaultConnectionService(ConnectionRepository connectionRepository, Clock clock, ConnectionTools tools) {
        this.connectionRepository = Objects.requireNonNull(connectionRepository, "connectionRepository");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.tools = Objects.requireNonNull(tools, "tools");
    }

    @Override
    public List<Connection> getConnections(UserId userId, String provider) {
        Objects.requireNonNull(userId, "userId");
        return connectionRepository.findByUser(userId).stream()
                .filter(c -> c.provider().equals(provider))
                .sorted(defaultFirst())
                .toList();
    }

    /** Everything {@code userId} has attached, grouped the same way. */
    @TestOnly
    public List<Connection> all(UserId userId) {
        return connectionRepository.findByUser(userId).stream()
                .sorted(Comparator.comparing(Connection::provider).thenComparing(defaultFirst()))
                .toList();
    }

    @Override
    public Optional<Connection> resolve(UserId userId, String provider, String key) {
        if (userId == null) return Optional.empty();
        List<Connection> candidates = getConnections(userId, provider);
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

    @Override
    public Connection add(UserId userId, String provider, String label,
                          Map<String, String> values, Set<String> secretFields) {
        Split split = Split.of(values, secretFields, Map.of());
        return attach(userId, provider, label, split.credentials(), split.settings());
    }

    @Override
    public Connection attach(UserId userId, String provider, String label,
                             UserCredentials credentials, Map<String, String> settings) {
        Objects.requireNonNull(userId, "userId");
        synchronized (lockFor(userId)) {
            List<Connection> existing = getConnections(userId, provider);
            Connection created = Connection.of(userId, provider,
                            uniqueKey(existing, Connection.keyFrom(label)), clock.instant())
                    .withLabel(label).withCredentials(credentials).withSettings(settings)
                    .withDefault(existing.isEmpty());
            connectionRepository.save(created);
            return created;
        }
    }

    @Override
    public Connection replaceCredentials(ConnectionId id, UserCredentials credentials) {
        Connection owner = connectionRepository.findById(id).orElseThrow(() -> noSuch(id));
        synchronized (lockFor(owner.userId())) {
            Connection stored = connectionRepository.findById(id).orElseThrow(() -> noSuch(id));
            // Fresh credentials put it back in service: whatever was refused was the old ones.
            Connection renewed = stored.withCredentials(credentials)
                    .withState(ConnectionState.CONNECTED, null).withUpdatedAt(clock.instant());
            connectionRepository.save(renewed);
            return renewed;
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
                        .withCredentials(credentials).withSettings(settings)
                        .withState(ConnectionState.CONNECTED, null)
                        .withLabel(label == null || label.isBlank() ? stored.label() : label)
                        .withUpdatedAt(clock.instant());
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
                Connection renamed = stored.withLabel(label.strip()).withUpdatedAt(clock.instant());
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
            for (Connection other : getConnections(userId, target.provider())) {
                if (other.isDefault() && !other.id().equals(id)) {
                    connectionRepository.save(other.withDefault(false).withUpdatedAt(now));
                }
            }
            connectionRepository.save(target.withDefault(true).withUpdatedAt(now));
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
                getConnections(userId, target.provider()).stream().findFirst()
                        .ifPresent(next -> connectionRepository.save(
                                next.withDefault(true).withUpdatedAt(clock.instant())));
            }
            return true;
        }
    }

    @Override
    public void markUnusable(ConnectionId id, ConnectionState state, String detail) {
        connectionRepository.findById(id).ifPresent(owner -> {
            synchronized (lockFor(owner.userId())) {
                connectionRepository.findById(id).ifPresent(stored ->
                        connectionRepository.save(stored.withState(state, detail).withUpdatedAt(clock.instant())));
            }
        });
    }

    @Override
    public void markUsable(ConnectionId id) {
        connectionRepository.findById(id).ifPresent(owner -> {
            synchronized (lockFor(owner.userId())) {
                connectionRepository.findById(id).filter(c -> !c.usable()).ifPresent(stored ->
                        connectionRepository.save(
                                stored.withState(ConnectionState.CONNECTED, null).withUpdatedAt(clock.instant())));
            }
        });
    }

    @Override
    public List<ConnectionSpec> getConnectionSpecs() {
        return tools.toolRegistry().get().map(ToolRegistry::connectionSpecs).orElse(List.of());
    }

    @Override
    public Optional<ConnectionSpec> findConnectionSpec(String provider) {
        return getConnectionSpecs().stream().filter(spec -> spec.provider().equals(provider)).findFirst();
    }

    @Override
    public Optional<ConnectionTester> findConnectionTester(String provider) {
        return tools.toolRegistry().get().flatMap(registry -> registry.connectionTesterOf(provider));
    }

    @Override
    public Optional<ConnectionTest> test(UserId userId, ConnectionId id) {
        Connection connection = find(userId, id).orElse(null);
        ConnectionTester tester = connection == null ? null : findConnectionTester(connection.provider()).orElse(null);
        if (tester == null) return Optional.empty();
        ConnectionTest verdict = run(tester, tools.renew().apply(connection));
        if (verdict.ok()) markUsable(id);
        else markUnusable(id, ConnectionState.ERROR, verdict.message());
        return Optional.of(verdict);
    }

    @Override
    public int updateSetupNotices(UserId userId, String connectHref) {
        Objects.requireNonNull(userId, "userId");
        NotificationService notificationService = tools.notificationService().get().orElse(null);
        if (notificationService == null) return 0;
        try {
            List<ConnectionSpec> missing = getConnectionSpecs().stream()
                    .filter(spec -> getConnections(userId, spec.provider()).isEmpty()).toList();
            return SetupNotices.update(notificationService, userId, missing, connectHref);
        } catch (RuntimeException e) {
            log.warn("Connection setup check failed for {} — skipped", userId.value(), e);
            return 0;
        }
    }

    private static ConnectionTest run(ConnectionTester tester, Connection subject) {
        try {
            return tester.test(subject);
        } catch (RuntimeException e) {
            log.warn("The connection test for provider '{}' threw", subject.provider(), e);
            return ConnectionTest.failed("The test itself failed: " + e.getMessage());
        }
    }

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
