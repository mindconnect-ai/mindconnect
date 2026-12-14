package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the installed tools want a user to connect, and what that user has
 * connected — the one place the tool registry and the connection store meet.
 *
 * <p>Both sides are optional: a runtime that assembled no tools declares nothing,
 * and one that keeps no connections cannot store anything. Either way this
 * answers empty rather than failing, so the profile page renders a sentence
 * instead of an error.
 */
public class ToolConnectionService {

    private static final Logger log = LoggerFactory.getLogger(ToolConnectionService.class);

    private final ManagementRuntime runtime;

    public ToolConnectionService(ManagementRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    /** What the installed tools ask a user to connect, one spec per provider; empty without tools. */
    public List<ConnectionSpec> connectionSpecs() {
        return toolRegistry().map(ToolRegistry::connectionSpecs).orElse(List.of());
    }

    /** The spec of {@code provider}, if an installed tool asks for it. */
    public Optional<ConnectionSpec> connectionSpecOf(String provider) {
        return connectionSpecs().stream().filter(s -> s.provider().equals(provider)).findFirst();
    }

    /** The tester the tools of {@code provider} offer, if any. */
    public Optional<ConnectionTester> testerOf(String provider) {
        return toolRegistry().flatMap(registry -> registry.connectionTesterOf(provider));
    }

    /**
     * Tests {@code connection} with its provider's tester, renewing a signed-in one first, and records the
     * verdict on the stored connection; empty when the provider offers no test.
     */
    public Optional<ConnectionTest> testAndRecord(Connection connection) {
        ConnectionTester tester = testerOf(connection.provider()).orElse(null);
        if (tester == null) return Optional.empty();
        Connection subject = oauthConnections().map(renew -> renew.ensureFresh(connection)).orElse(connection);
        ConnectionTest verdict = run(tester, subject);
        record(connection, verdict);
        return Optional.of(verdict);
    }

    private static ConnectionTest run(ConnectionTester tester, Connection subject) {
        try {
            return tester.test(subject);
        } catch (RuntimeException e) {
            log.warn("The connection test for provider '{}' threw", subject.provider(), e);
            return ConnectionTest.failed("The test itself failed: " + e.getMessage());
        }
    }

    private void record(Connection connection, ConnectionTest verdict) {
        connectionService().ifPresent(service -> {
            if (verdict.ok()) service.markUsable(connection.id());
            else service.markUnusable(connection.id(), ConnectionState.ERROR, verdict.message());
        });
    }

    /**
     * Takes a connection just created by a sign-in: tests it and, when the test names the account it
     * reached, stores that name as its label and account setting.
     */
    public AcceptedConnection acceptNewConnection(Connection created) {
        Optional<ConnectionTest> test = testAndRecord(created);
        Connection named = test.flatMap(ConnectionTest::namedAccount)
                .flatMap(account -> connectionService().flatMap(service -> service.update(created.userId(),
                        created.id(), account, Map.of(OAuthConnections.ACCOUNT_SETTING, account), Set.of())))
                .orElse(created);
        return new AcceptedConnection(named, test);
    }

    public record AcceptedConnection(Connection connection, Optional<ConnectionTest> test) { }

    /**
     * Replaces the credentials of {@code stored} after a renewed sign-in, unless the sign-in reached
     * another account than the one recorded; the answer says whether it was renewed.
     *
     * @throws IllegalStateException if the runtime keeps no connections
     */
    public Reconnection reconnect(Connection stored, UserCredentials credentials) {
        ConnectionService service = connectionServiceOrFail();
        Optional<ConnectionTest> test = testerOf(stored.provider())
                .map(tester -> run(tester, stored.withCredentials(credentials)));
        String recorded = stored.settings().get(OAuthConnections.ACCOUNT_SETTING);
        String signedIn = test.flatMap(ConnectionTest::namedAccount).orElse(null);
        if (recorded != null && !recorded.equalsIgnoreCase(signedIn)) {
            return new Reconnection(stored, test, false);
        }
        Connection renewed = service.replaceCredentials(stored.id(), credentials);
        if (recorded == null && signedIn != null) {
            renewed = service.update(stored.userId(), stored.id(), null,
                    Map.of(OAuthConnections.ACCOUNT_SETTING, signedIn), Set.of()).orElse(renewed);
        }
        test.ifPresent(verdict -> record(stored, verdict));
        return new Reconnection(service.find(stored.userId(), stored.id()).orElse(renewed), test, true);
    }

    public record Reconnection(Connection connection, Optional<ConnectionTest> test, boolean renewed) { }

    /** Whether the runtime keeps connections at all. */
    public boolean keepsConnections() {
        return connectionService().isPresent();
    }

    /** The connections {@code user} keeps for {@code provider}; empty without a connection store. */
    public List<Connection> connectionsOf(UserId user, String provider) {
        return connectionService().map(service -> service.getConnections(user, provider)).orElse(List.of());
    }

    /** The connection {@code id} of {@code user}, if it is theirs and the runtime keeps connections. */
    public Optional<Connection> findConnection(UserId user, ConnectionId id) {
        return connectionService().flatMap(service -> service.find(user, id));
    }

    /**
     * Attaches a new account of {@code provider} to {@code user} from what the connect form produced.
     *
     * @param secretFields which of {@code values} the provider's schema marked secret
     * @throws IllegalArgumentException if the values do not make a connection
     * @throws IllegalStateException if the runtime keeps no connections
     */
    public Connection addConnection(UserId user, String provider, String label, Map<String, String> values,
                                    Set<String> secretFields) {
        return connectionServiceOrFail().add(user, provider, label, values, secretFields);
    }

    /**
     * Replaces the values of the connection {@code id} of {@code user}; a blank secret keeps the stored one.
     *
     * @throws IllegalArgumentException if the values do not make a connection
     * @throws IllegalStateException if the runtime keeps no connections
     */
    public Optional<Connection> changeConnection(UserId user, ConnectionId id, String label,
                                                 Map<String, String> values, Set<String> secretFields) {
        return connectionServiceOrFail().update(user, id, label, values, secretFields);
    }

    /**
     * Gives the connection {@code id} of {@code user} a new name and nothing else.
     *
     * @throws IllegalStateException if the runtime keeps no connections
     */
    public Optional<Connection> renameConnection(UserId user, ConnectionId id, String label) {
        return connectionServiceOrFail().rename(user, id, label);
    }

    /** Makes the connection {@code id} the default of {@code user} for its provider; nothing without a store. */
    public void makeDefaultConnection(UserId user, ConnectionId id) {
        connectionService().ifPresent(service -> service.setDefault(user, id));
    }

    /** Detaches the connection {@code id} from {@code user}; nothing without a store. */
    public void removeConnection(UserId user, ConnectionId id) {
        connectionService().ifPresent(service -> service.remove(user, id));
    }

    /** The fields of {@code schema} that hold a secret, to be stored encrypted. */
    public static Set<String> secretFields(Schema schema) {
        if (schema == null || schema.getProperties() == null) {
            return Set.of();
        }
        Set<String> secrets = new LinkedHashSet<>();
        schema.getProperties().forEach((name, property) -> {
            if (property.getFormat() == Schema.Format.PASSWORD) secrets.add(name);
        });
        return secrets;
    }

    private Optional<ToolRegistry> toolRegistry() {
        return runtime.find(ToolRegistry.class);
    }

    private Optional<ConnectionService> connectionService() {
        return runtime.find(ConnectionService.class);
    }

    private ConnectionService connectionServiceOrFail() {
        return connectionService().orElseThrow(() -> new IllegalStateException("This host keeps no connections"));
    }

    private Optional<OAuthConnections> oauthConnections() {
        return runtime.find(OAuthConnections.class);
    }
}
