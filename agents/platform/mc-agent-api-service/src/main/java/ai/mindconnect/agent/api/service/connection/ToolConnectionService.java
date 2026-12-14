package ai.mindconnect.agent.api.service.connection;

import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.credentials.oauth.OAuthConnections;
import ai.mindconnect.credentials.port.in.ConnectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** A connection a provider sign-in brought: tested and named after the account it reached, or renewed in place. */
public class ToolConnectionService {

    private static final Logger log = LoggerFactory.getLogger(ToolConnectionService.class);

    private final ManagementRuntime runtime;

    public ToolConnectionService(ManagementRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
    }

    public AcceptedConnection acceptNewConnection(Connection created) {
        ConnectionService service = connectionService();
        Optional<ConnectionTest> test = service.test(created.userId(), created.id());
        Connection named = test.flatMap(ConnectionTest::namedAccount)
                .flatMap(account -> service.update(created.userId(), created.id(), account,
                        Map.of(OAuthConnections.ACCOUNT_SETTING, account), Set.of()))
                .orElse(created);
        return new AcceptedConnection(named, test);
    }

    public record AcceptedConnection(Connection connection, Optional<ConnectionTest> test) { }

    public Reconnection reconnect(Connection stored, UserCredentials credentials) {
        ConnectionService service = connectionService();
        Optional<ConnectionTest> test = service.findConnectionTester(stored.provider())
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
        test.filter(verdict -> !verdict.ok())
                .ifPresent(verdict -> service.markUnusable(stored.id(), ConnectionState.ERROR, verdict.message()));
        return new Reconnection(service.find(stored.userId(), stored.id()).orElse(renewed), test, true);
    }

    public record Reconnection(Connection connection, Optional<ConnectionTest> test, boolean renewed) { }

    private static ConnectionTest run(ConnectionTester tester, Connection subject) {
        try {
            return tester.test(subject);
        } catch (RuntimeException e) {
            log.warn("The connection test for provider '{}' threw", subject.provider(), e);
            return ConnectionTest.failed("The test itself failed: " + e.getMessage());
        }
    }

    private ConnectionService connectionService() {
        return runtime.find(ConnectionService.class)
                .orElseThrow(() -> new IllegalStateException("This host keeps no connections"));
    }
}
