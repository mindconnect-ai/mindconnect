package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.admin.setup.ToolConnectionService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The user's connections as the chat shows them, from the store the profile
 * page keeps, with the profile's Connections tab as the place to fix one.
 *
 * <p>A check runs each connection's test ({@link ToolConnectionService#test}, which
 * writes the verdict back) — at most once per {@link #RECHECK_AFTER} per
 * connection, so opening the picker twice does not sign in twice, and for at
 * most {@link #TIMEOUT}. A test still running then keeps what was stored: a
 * slow server is not a refused sign-in. Nothing is tested in the background.
 */
public class AdminChatConnectionSource implements ChatConnectionSource {

    private static final Logger log = LoggerFactory.getLogger(AdminChatConnectionSource.class);

    /** How long a connection's test result counts before a picker tries it again. */
    static final Duration RECHECK_AFTER = Duration.ofMinutes(5);

    /** How long a picker waits for the tests before it keeps what was stored. */
    static final Duration TIMEOUT = Duration.ofSeconds(5);

    static final String CONNECTIONS_HREF = "/admin/profile?section=connections";

    private final ToolConnectionService toolConnectionService;
    /** When each connection was last tried out by a check. */
    private final Map<ConnectionId, Instant> tested = new ConcurrentHashMap<>();
    private final ExecutorService testRunner = Executors.newVirtualThreadPerTaskExecutor();
    private Clock clock = Clock.systemUTC();
    private Duration timeout = TIMEOUT;

    public AdminChatConnectionSource(ToolConnectionService toolConnectionService) {
        this.toolConnectionService = toolConnectionService;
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
        List<CompletableFuture<?>> running = new ArrayList<>();
        for (Connection connection : stored(user, providers)) {
            Instant last = tested.get(connection.id());
            if (last != null && last.plus(RECHECK_AFTER).isAfter(now)) continue;
            if (toolConnectionService.tester(connection.provider()).isEmpty()) continue;
            tested.put(connection.id(), now);
            running.add(CompletableFuture.runAsync(() -> toolConnectionService.test(connection), testRunner));
        }
        await(running);
        return of(user, providers);
    }

    @Override
    public String connectHref() {
        return toolConnectionService.available() ? CONNECTIONS_HREF : null;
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
        if (user == null || providers == null) return List.of();
        return providers.stream().flatMap(provider -> toolConnectionService.of(user, provider).stream()).toList();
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
