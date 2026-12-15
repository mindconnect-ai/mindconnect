package ai.mindconnect.agent.admin.chat;

import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource.Account;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource.State;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.credentials.service.ConnectionTools;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.schema.Schema;
import org.junit.jupiter.api.Test;

import java.util.function.Supplier;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** The chat's view of a user's connections: stored state, and a check that is cached and bounded. */
class AdminChatConnectionSourceTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final Set<String> SSH = Set.of("ssh");

    private final ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository(),
            Clock.systemUTC(), new ConnectionTools(provider(toolRegistry()), connection -> connection, Optional::empty));
    private final AtomicInteger tests = new AtomicInteger();
    private ConnectionTester tester = connection -> {
        tests.incrementAndGet();
        return ConnectionTest.failed("Permission denied");
    };
    private Instant now = Instant.parse("2026-12-05T10:00:00Z");

    private final AdminChatConnectionSource connections = new AdminChatConnectionSource(runtime(ScopeSupplier.local()))
            .clock(new Clock() {
                @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(java.time.ZoneId zone) { return this; }
                @Override public Instant instant() { return now; }
            });

    @Test
    void the_stored_state_is_shown_without_trying_anything() {
        service.add(ALICE, "ssh", "Box", Map.of("host", "box"), Set.of());

        assertThat(connections.of(ALICE, SSH))
                .containsExactly(new Account("ssh", "Box", State.CONNECTED, null));
        assertThat(tests).hasValue(0);
        assertThat(connections.connectHref()).isEqualTo("/admin/profile?section=connections");
    }

    @Test
    void a_check_writes_the_verdict_back_and_is_not_repeated_within_five_minutes() {
        Connection box = service.add(ALICE, "ssh", "Box", Map.of("host", "box"), Set.of());

        assertThat(connections.checked(ALICE, SSH))
                .containsExactly(new Account("ssh", "Box", State.ERROR, "Permission denied"));
        assertThat(tests).hasValue(1);

        service.markUsable(box.id());
        now = now.plus(Duration.ofMinutes(4));
        assertThat(connections.checked(ALICE, SSH)).extracting(Account::state).containsExactly(State.CONNECTED);
        assertThat(tests).hasValue(1);

        now = now.plus(Duration.ofMinutes(2));
        assertThat(connections.checked(ALICE, SSH)).extracting(Account::state).containsExactly(State.ERROR);
        assertThat(tests).hasValue(2);
    }

    @Test
    void a_test_that_takes_too_long_keeps_the_stored_state() throws Exception {
        service.add(ALICE, "ssh", "Box", Map.of("host", "box"), Set.of());
        CountDownLatch release = new CountDownLatch(1);
        tester = connection -> {
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ConnectionTest.failed("too late");
        };

        List<Account> shown = connections.timeout(Duration.ofMillis(50)).checked(ALICE, SSH);

        assertThat(shown).extracting(Account::state).containsExactly(State.CONNECTED);
        release.countDown();
    }

    @Test
    void the_check_runs_in_the_scope_of_the_request_that_asks_for_it() {
        service.add(ALICE, "ssh", "Box", Map.of("host", "box"), Set.of());
        ThreadBoundScopeSupplier strict = ScopeSupplier.strict();
        List<Scope> seen = new CopyOnWriteArrayList<>();
        tester = connection -> {
            seen.add(strict.get());
            return ConnectionTest.ok("fine");
        };
        Scope request = Scope.of(new Namespace("acme"), ALICE);

        strict.runIn(request, () -> new AdminChatConnectionSource(runtime(strict)).checked(ALICE, SSH));

        assertThat(seen).containsExactly(request);
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private ToolRegistry toolRegistry() {
        return new ToolRegistry() {
            @Override public Optional<Tool> resolve(ToolBinding binding,
                    Optional<ToolCallScope> scope) { return Optional.empty(); }
            @Override public List<ConnectionSpec> connectionSpecs() {
                return List.of(ConnectionSpec.form("ssh", "SSH server", Schema.object()));
            }
            @Override public Optional<ConnectionTester> connectionTesterOf(String provider) {
                return "ssh".equals(provider) ? Optional.of(connection -> tester.test(connection)) : Optional.empty();
            }
        };
    }

    /** A runtime with the connections and the scope supplier of a host. */
    private LocalManagementRuntime runtime(ScopeSupplier scope) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(ConnectionService.class, () -> service);
        registry.provide(ScopeSupplier.class, () -> scope);
        registry.start();
        return RegistryRuntime.over(registry);
    }

    /** What a host hands out: {@code value}, empty for null. */
    private static <T> Supplier<Optional<T>> provider(T value) {
        return () -> Optional.ofNullable(value);
    }
}
