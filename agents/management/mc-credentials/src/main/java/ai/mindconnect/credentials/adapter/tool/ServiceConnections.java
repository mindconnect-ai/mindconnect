package ai.mindconnect.credentials.adapter.tool;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.domain.ToolConnection;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.port.in.ConnectionService;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The tool side of {@link ConnectionService}: what the binding decorator asks
 * when it needs to know whose account a call runs on.
 *
 * <p>Thin on purpose. The rules — one default per provider, stable keys, a
 * blank secret meaning "leave it" — belong to the service, because an OAuth
 * callback has to follow them too. This only narrows the entity to the view a
 * tool is allowed to see, and lets that view report a refused sign-in back
 * ({@link ToolConnection#reject}).
 *
 * <p>A token that is about to run out is renewed here, on the way to the tool,
 * rather than inside the tools or on a timer: this is the one place every call
 * passes through, and a token is worth renewing exactly when somebody is about
 * to use it.
 */
public class ServiceConnections implements ConnectionResolver {

    private final ConnectionService connectionService;
    private final UnaryOperator<Connection> renew;

    /** @param renew what a resolved connection goes through before a tool gets it — the OAuth refresh, or {@code UnaryOperator.identity()} */
    public ServiceConnections(ConnectionService connectionService, UnaryOperator<Connection> renew) {
        this.connectionService = Objects.requireNonNull(connectionService, "connectionService");
        this.renew = Objects.requireNonNull(renew, "renew");
    }

    @Override
    public List<ToolConnection> getConnections(UserId userId, String provider) {
        // Listing is for building a schema — nothing is used yet, so nothing is renewed.
        return connectionService.getConnections(userId, provider).stream().map(this::reporting).toList();
    }

    @Override
    public Optional<ToolConnection> resolve(UserId userId, String provider, String key) {
        return connectionService.resolve(userId, provider, key).map(renew).map(this::reporting);
    }

    private ToolConnection reporting(Connection connection) {
        return new Reporting(connection, connectionService);
    }

    /** The stored connection as a tool sees it; a refusal it reports marks the stored record. */
    private record Reporting(Connection connection, ConnectionService service) implements ToolConnection {

        @Override public String key() { return connection.key(); }
        @Override public String label() { return connection.label(); }
        @Override public String provider() { return connection.provider(); }
        @Override public String value(String field) { return connection.value(field); }
        @Override public boolean usable() { return connection.usable(); }

        @Override
        public void reject(String reason) {
            service.markUnusable(connection.id(), ConnectionState.ERROR, reason);
        }

        @Override
        public String toString() {
            return connection.toString();
        }
    }
}
