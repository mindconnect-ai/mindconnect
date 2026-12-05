package ai.mindconnect.adminui.setup;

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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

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
@Service
public class ToolConnections {

    private static final Logger log = LoggerFactory.getLogger(ToolConnections.class);

    private final ObjectProvider<ToolRegistry> tools;
    private final ObjectProvider<ConnectionService> connections;
    private final ObjectProvider<OAuthConnections> oauth;

    /** @param oauth {@code null} for no OAuth side: a test then runs on the token as stored */
    public ToolConnections(ObjectProvider<ToolRegistry> tools, ObjectProvider<ConnectionService> connections,
                           ObjectProvider<OAuthConnections> oauth) {
        this.tools = Objects.requireNonNull(tools, "tools");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.oauth = oauth;
    }

    /** What the classpath asks to be connected, one entry per provider. */
    public List<ConnectionSpec> specs() {
        ToolRegistry registry = tools.getIfAvailable();
        return registry == null ? List.of() : registry.connectionSpecs();
    }

    public Optional<ConnectionSpec> spec(String provider) {
        return specs().stream().filter(s -> s.provider().equals(provider)).findFirst();
    }

    /** How to try a connection of {@code provider} out, if its source offers a way. */
    public Optional<ConnectionTester> tester(String provider) {
        ToolRegistry registry = tools.getIfAvailable();
        return registry == null ? Optional.empty() : registry.connectionTesterOf(provider);
    }

    /**
     * Tries the connection out and records the verdict on it: a pass puts it
     * back in service, a failure marks it with the reason, so the Status
     * column says what the toast said after the toast is gone. Empty when the
     * provider offers no test.
     *
     * <p>An OAuth token is renewed first, like on the way to a tool — a test
     * that fails on a token that would have been refreshed anyway proves
     * nothing. A tester that throws is a failed test, not a failed page.
     */
    public Optional<ConnectionTest> test(Connection connection) {
        ConnectionTester tester = tester(connection.provider()).orElse(null);
        if (tester == null) return Optional.empty();
        OAuthConnections renew = oauth == null ? null : oauth.getIfAvailable();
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

    /**
     * A connection that was just made by signing in somewhere else: it is
     * tried out at once, and when the test says whose account it is, it is
     * named after that account. Until then it only carried the card's name,
     * and a person with two accounts of one kind could not tell them apart.
     *
     * @return the connection as it is now, and the test when the source
     *         offered one
     */
    public Arrival arrived(Connection created) {
        Optional<ConnectionTest> test = test(created);
        // The account is recorded too, so that signing in again later can be checked against it.
        Connection named = test.flatMap(ConnectionTest::namedAccount)
                .flatMap(account -> service().flatMap(service -> service.update(created.userId(), created.id(),
                        account, Map.of(OAuthConnections.ACCOUNT_SETTING, account), Set.of())))
                .orElse(created);
        return new Arrival(named, test);
    }

    /** What {@link #arrived} found: the connection, possibly renamed, and the test's verdict. */
    public record Arrival(Connection connection, Optional<ConnectionTest> test) { }

    /**
     * A connection signed in to again, for credentials that stopped working:
     * the new ones go into the same connection, so its key, name, default and
     * the tools bound to it stay as they are.
     *
     * <p>Only when it is the same account. The new credentials are tried out
     * before anything is stored, and when the connection has recorded whose it
     * is and the test names somebody else — or cannot name anybody — nothing
     * is changed: the person meant to add a second account, or picked the
     * wrong one at the provider. A connection made before accounts were
     * recorded takes the new ones, and records the account from now on.
     *
     * @param stored      the connection as it is stored, already known to be the caller's
     * @param credentials what the sign-in brought
     */
    public Reconnection reconnect(Connection stored, UserCredentials credentials) {
        ConnectionService service = service().orElseThrow(() ->
                new IllegalStateException("This host keeps no connections"));
        Optional<ConnectionTest> test = tester(stored.provider())
                .map(tester -> run(tester, stored.withCredentials(credentials, stored.updatedAt())));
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

    /**
     * What {@link #reconnect} did.
     *
     * @param connection the connection as it is now — untouched when it was refused
     * @param test       what the new credentials' test said, when the source offers one
     * @param renewed    false when the sign-in was another account, or could not be told
     */
    public record Reconnection(Connection connection, Optional<ConnectionTest> test, boolean renewed) { }

    /** True when this host can store a connection at all. */
    public boolean available() {
        return connections.getIfAvailable() != null;
    }

    /** What {@code user} has attached for {@code provider}, their default first. */
    public List<Connection> of(UserId user, String provider) {
        ConnectionService service = connections.getIfAvailable();
        return service == null ? List.of() : service.of(user, provider);
    }

    /** Empty on a host without a store. */
    public Optional<ConnectionService> service() {
        return Optional.ofNullable(connections.getIfAvailable());
    }

    /**
     * Which fields of a form are secrets, as the schema says — everything a
     * {@code Format.PASSWORD} marks. The split between the readable half and
     * the encrypted half is made here and nowhere else, so a tool cannot get
     * it wrong and a form cannot be tricked into it.
     */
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

    /** Whether any installed tool asks for a connection this host could store. */
    public boolean anythingToConnect() {
        return available() && !specs().isEmpty();
    }
}
