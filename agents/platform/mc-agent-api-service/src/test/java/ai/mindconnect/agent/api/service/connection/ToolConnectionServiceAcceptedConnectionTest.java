package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.agent.api.service.RegistryRuntime;
import ai.mindconnect.credentials.service.ConnectionTools;
import ai.mindconnect.credentials.service.DefaultConnectionService;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.adapter.memory.InMemoryConnectionRepository;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.OAuth2UserCreds;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** A connection that just arrived through a sign-in: tried out, and named after whose it is. */
class ToolConnectionServiceAcceptedConnectionTest {

    private static final ConnectionSpec MICROSOFT = ConnectionSpec.form("microsoft", "Microsoft account", Schema.object());

    private final AtomicReference<ConnectionTester> tester = new AtomicReference<>();
    private final ConnectionService service = new DefaultConnectionService(new InMemoryConnectionRepository(),
            Clock.systemUTC(), new ConnectionTools(() -> Optional.of(registry()), connection -> connection,
                    Optional::empty));
    private final UserId david = UserId.of("david");

    @Test
    void a_test_that_names_the_account_renames_the_connection_and_its_verdict_is_handed_back() {
        ToolConnectionService connections = connections(
                c -> ConnectionTest.ok("Signed in to Microsoft as David <david@example.com>.", "david@example.com"));
        Connection created = service.add(david, "microsoft", "Microsoft account", Map.of(), Set.of());

        ToolConnectionService.AcceptedConnection acceptedConnection = connections.acceptNewConnection(created);

        assertThat(acceptedConnection.connection().label()).isEqualTo("david@example.com");
        assertThat(acceptedConnection.connection().key()).isEqualTo(created.key());
        assertThat(acceptedConnection.test()).map(ConnectionTest::message).contains("Signed in to Microsoft as David <david@example.com>.");
        assertThat(service.find(david, created.id()).orElseThrow().label()).isEqualTo("david@example.com");
    }

    @Test
    void a_source_that_does_not_say_leaves_the_cards_name() {
        ToolConnectionService connections = connections(c -> ConnectionTest.ok("Signed in."));
        Connection created = service.add(david, "microsoft", "Microsoft account", Map.of(), Set.of());

        assertThat(connections.acceptNewConnection(created).connection().label()).isEqualTo("Microsoft account");
    }

    @Test
    void a_failed_test_keeps_the_name_and_marks_the_connection() {
        ToolConnectionService connections = connections(c -> ConnectionTest.failed("The token was refused."));
        Connection created = service.add(david, "microsoft", "Microsoft account", Map.of(), Set.of());

        ToolConnectionService.AcceptedConnection acceptedConnection = connections.acceptNewConnection(created);

        assertThat(acceptedConnection.connection().label()).isEqualTo("Microsoft account");
        Connection stored = service.find(david, created.id()).orElseThrow();
        assertThat(stored.state()).isEqualTo(ConnectionState.ERROR);
        assertThat(stored.stateDetail()).isEqualTo("The token was refused.");
    }

    @Test
    void a_source_without_a_test_hands_the_connection_back_untouched() {
        ToolConnectionService connections = connections(null);
        Connection created = service.add(david, "microsoft", "Microsoft account", Map.of(), Set.of());

        ToolConnectionService.AcceptedConnection acceptedConnection = connections.acceptNewConnection(created);

        assertThat(acceptedConnection.connection()).isEqualTo(created);
        assertThat(acceptedConnection.test()).isEmpty();
    }

    @Test
    void the_arrival_records_whose_account_it_is() {
        ToolConnectionService connections = connections(c -> ConnectionTest.ok("Signed in.", "david@example.com"));
        Connection created = signedIn(null, "old-token");

        connections.acceptNewConnection(created);

        assertThat(service.find(david, created.id()).orElseThrow().settings())
                .containsEntry(OAuthConnections.ACCOUNT_SETTING, "david@example.com");
    }

    @Test
    void reconnecting_puts_the_new_token_into_the_same_connection_and_back_in_service() {
        ToolConnectionService connections = connections(c -> ConnectionTest.ok("Signed in.", "David@Example.com"));
        Connection stored = signedIn("david@example.com", "old-token");
        service.setDefault(david, stored.id());
        service.markUnusable(stored.id(), ConnectionState.EXPIRED, "The refresh token was revoked.");

        ToolConnectionService.Reconnection result = connections.reconnect(
                service.find(david, stored.id()).orElseThrow(), token("new-token"));

        assertThat(result.renewed()).isTrue();
        Connection now = service.find(david, stored.id()).orElseThrow();
        assertThat(now.key()).isEqualTo(stored.key());
        assertThat(now.label()).isEqualTo("My Microsoft");
        assertThat(now.isDefault()).isTrue();
        assertThat(now.state()).isEqualTo(ConnectionState.CONNECTED);
        assertThat(now.stateDetail()).isNull();
        assertThat(now.value(Connection.ACCESS_TOKEN)).isEqualTo("new-token");
        assertThat(service.getConnections(david, "microsoft")).hasSize(1);
    }

    @Test
    void reconnecting_with_another_account_changes_nothing() {
        ToolConnectionService connections = connections(c -> ConnectionTest.ok("Signed in.", "someone@example.com"));
        Connection stored = signedIn("david@example.com", "old-token");
        service.markUnusable(stored.id(), ConnectionState.EXPIRED, "The refresh token was revoked.");

        ToolConnectionService.Reconnection result = connections.reconnect(
                service.find(david, stored.id()).orElseThrow(), token("new-token"));

        assertThat(result.renewed()).isFalse();
        assertThat(result.test()).flatMap(ConnectionTest::namedAccount).contains("someone@example.com");
        Connection now = service.find(david, stored.id()).orElseThrow();
        assertThat(now.value(Connection.ACCESS_TOKEN)).isEqualTo("old-token");
        assertThat(now.state()).isEqualTo(ConnectionState.EXPIRED);
    }

    @Test
    void reconnecting_when_the_account_cannot_be_told_changes_nothing() {
        ToolConnectionService connections = connections(c -> ConnectionTest.failed("Graph is down."));
        Connection stored = signedIn("david@example.com", "old-token");

        assertThat(connections.reconnect(stored, token("new-token")).renewed()).isFalse();
        assertThat(service.find(david, stored.id()).orElseThrow().value(Connection.ACCESS_TOKEN)).isEqualTo("old-token");
    }

    @Test
    void an_older_connection_without_a_recorded_account_is_reconnected_and_records_it() {
        ToolConnectionService connections = connections(c -> ConnectionTest.ok("Signed in.", "david@example.com"));
        Connection stored = signedIn(null, "old-token");

        assertThat(connections.reconnect(stored, token("new-token")).renewed()).isTrue();

        Connection now = service.find(david, stored.id()).orElseThrow();
        assertThat(now.value(Connection.ACCESS_TOKEN)).isEqualTo("new-token");
        assertThat(now.label()).isEqualTo("My Microsoft");
        assertThat(now.settings()).containsEntry(OAuthConnections.ACCOUNT_SETTING, "david@example.com")
                .containsEntry(OAuthConnections.PROVIDER_SETTING, "ms-graph");
    }

    // ── fixtures ────────────────────────────────────────────────────────────

    private Connection signedIn(String account, String accessToken) {
        Map<String, String> settings = new java.util.LinkedHashMap<>();
        settings.put(OAuthConnections.PROVIDER_SETTING, "ms-graph");
        if (account != null) settings.put(OAuthConnections.ACCOUNT_SETTING, account);
        return service.attach(david, "microsoft", "My Microsoft", token(accessToken), settings);
    }

    private static OAuth2UserCreds token(String accessToken) {
        return new OAuth2UserCreds(accessToken, "refresh", Instant.now().plusSeconds(3600), List.of(), Map.of());
    }

    private ToolConnectionService connections(ConnectionTester tester) {
        this.tester.set(tester);
        PluginRegistry plugins = new DefaultPluginRegistry();
        plugins.provide(ConnectionService.class, () -> service);
        return new ToolConnectionService(RegistryRuntime.over(plugins));
    }

    private ToolRegistry registry() {
        return new ToolRegistry() {
            @Override public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> scope) { return Optional.empty(); }
            @Override public List<ConnectionSpec> connectionSpecs() { return List.of(MICROSOFT); }
            @Override public Optional<ConnectionTester> connectionTesterOf(String provider) {
                return "microsoft".equals(provider) ? Optional.ofNullable(tester.get()) : Optional.empty();
            }
        };
    }
}
