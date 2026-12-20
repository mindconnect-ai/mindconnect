package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.port.in.ConnectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Embedded chat in the admin UI: the user's tool connections from the profile's store, rechecked
 * at most once per RECHECK_AFTER, with the Connections tab as the place to fix one.
 */
public class AdminChatConnectionSource implements ChatConnectionSource {

    private static final Logger log = LoggerFactory.getLogger(AdminChatConnectionSource.class);

    static final Duration RECHECK_AFTER = Duration.ofMinutes(5);

    static final Duration TIMEOUT = Duration.ofSeconds(5);

    static final String CONNECTIONS_HREF = "/admin/profile?section=connections";

    private final ManagementRuntime runtime;
    private final Map<ConnectionId, Instant> tested = new ConcurrentHashMap<>();
    private final ExecutorService testRunner = Executors.newVirtualThreadPerTaskExecutor();
    private Clock clock = Clock.systemUTC();
    private Duration timeout = TIMEOUT;

    public AdminChatConnectionSource(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    @TestOnly
    AdminChatConnectionSource clock(Clock clock) {
        this.clock = clock;
        return this;
    }

    @TestOnly
    AdminChatConnectionSource timeout(Duration timeout) {
        this.timeout = timeout;
        return this;
    }

    @Override
    public List<Account> of(UserId user, Set<String> providers) {
        return stored(user, providers).stream().map(AdminChatConnectionSource::account).toList();
    }

    @Override
    public List<Account> checked(UserId user, Set<String> providers) {
        Instant now = clock.instant();
        ConnectionService service = connectionService().orElse(null);
        if (service == null) return List.of();
        ScopeSupplier scope = runtime.get(ScopeSupplier.class);
        Scope caller = scope.get();
        List<CompletableFuture<?>> running = new ArrayList<>();
        for (Connection connection : stored(user, providers)) {
            Instant last = tested.get(connection.id());
            if (last != null && last.plus(RECHECK_AFTER).isAfter(now)) continue;
            if (service.findConnectionTester(connection.provider()).isEmpty()) continue;
            tested.put(connection.id(), now);
            // The test runs in the scope of the request that asks for it, handed over explicitly.
            running.add(CompletableFuture.runAsync(
                    () -> scope.runIn(caller, () -> service.test(user, connection.id())), testRunner));
        }
        await(running);
        return of(user, providers);
    }

    @Override
    public String connectHref() {
        return connectionService().isPresent() ? CONNECTIONS_HREF : null;
    }

    private void await(List<CompletableFuture<?>> running) {
        if (running.isEmpty()) return;
        try {
            CompletableFuture.allOf(running.toArray(CompletableFuture[]::new))
                    .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            log.debug("A connection test took longer than {}; the stored state stands", timeout);
        } catch (ExecutionException e) {
            log.warn("A connection test failed", e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private List<Connection> stored(UserId user, Set<String> providers) {
        ConnectionService service = connectionService().orElse(null);
        if (user == null || providers == null || service == null) return List.of();
        return providers.stream().flatMap(provider -> service.getConnections(user, provider).stream()).toList();
    }

    private Optional<ConnectionService> connectionService() {
        return runtime.find(ConnectionService.class);
    }

    private static Account account(Connection connection) {
        State state = switch (connection.state()) {
            case CONNECTED -> State.CONNECTED;
            case EXPIRED -> State.EXPIRED;
            case ERROR -> State.ERROR;
        };
        return new Account(connection.provider(), connection.label(), state, connection.stateDetail());
    }
}
