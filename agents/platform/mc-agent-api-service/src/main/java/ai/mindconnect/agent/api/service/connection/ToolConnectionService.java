package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.schema.Schema;

import java.util.function.Supplier;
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
 * <p>Both sides are optional: a host that assembled no tools declares nothing,
 * and one that keeps no connections cannot store anything. Either way this
 * answers empty rather than failing, so the profile page renders a sentence
 * instead of an error.
 */
public class ToolConnectionService {

    private static final Logger log = LoggerFactory.getLogger(ToolConnectionService.class);

    private final Supplier<Optional<ToolRegistry>> tools;
    private final Supplier<Optional<ConnectionService>> connections;
    private final Supplier<Optional<OAuthConnections>> oauth;

    public ToolConnectionService(Supplier<Optional<ToolRegistry>> tools, Supplier<Optional<ConnectionService>> connections,
                           Supplier<Optional<OAuthConnections>> oauth) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.oauth = oauth;
    }

    public List<ConnectionSpec> specs() {
        ToolRegistry registry = tools.get().orElse(null);
        return registry == null ? List.of() : registry.connectionSpecs();
    }

    public Optional<ConnectionSpec> spec(String provider) {
        return specs().stream().filter(s -> s.provider().equals(provider)).findFirst();
    }

    public Optional<ConnectionTester> tester(String provider) {
        ToolRegistry registry = tools.get().orElse(null);
        return registry == null ? Optional.empty() : registry.connectionTesterOf(provider);
    }

    public Optional<ConnectionTest> test(Connection connection) {
        ConnectionTester tester = tester(connection.provider()).orElse(null);
        if (tester == null) return Optional.empty();
        OAuthConnections renew = oauth == null ? null : oauth.get().orElse(null);
        Connection subject = renew == null ? connection : renew.ensureFresh(connection);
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
        service().ifPresent(service -> {
            if (verdict.ok()) service.markUsable(connection.id());
            else service.markUnusable(connection.id(), ConnectionState.ERROR, verdict.message());
        });
    }

    public Arrival arrived(Connection created) {
        Optional<ConnectionTest> test = test(created);
        Connection named = test.flatMap(ConnectionTest::namedAccount)
                .flatMap(account -> service().flatMap(service -> service.update(created.userId(), created.id(),
                        account, Map.of(OAuthConnections.ACCOUNT_SETTING, account), Set.of())))
                .orElse(created);
        return new Arrival(named, test);
    }

    public record Arrival(Connection connection, Optional<ConnectionTest> test) { }

    public Reconnection reconnect(Connection stored, UserCredentials credentials) {
        ConnectionService service = service().orElseThrow(() ->
                new IllegalStateException("This host keeps no connections"));
        Optional<ConnectionTest> test = tester(stored.provider())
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

    public boolean available() {
        return connections.get().isPresent();
    }

    public List<Connection> of(UserId user, String provider) {
        ConnectionService service = connections.get().orElse(null);
        return service == null ? List.of() : service.getConnections(user, provider);
    }

    public Optional<ConnectionService> service() {
        return connections.get();
    }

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
}
