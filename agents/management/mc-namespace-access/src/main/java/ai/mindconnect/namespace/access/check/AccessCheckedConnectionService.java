package ai.mindconnect.namespace.access.check;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessDeniedException;
import ai.mindconnect.agent.access.port.in.AccessGuard;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ConnectionTest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.credentials.domain.Connection;
import ai.mindconnect.credentials.domain.ConnectionId;
import ai.mindconnect.credentials.domain.ConnectionState;
import ai.mindconnect.credentials.domain.UserCredentials;
import ai.mindconnect.credentials.port.in.ConnectionService;
import ai.mindconnect.credentials.port.out.ConnectionRepository;

/**
 * The users' connections as whoever the current work runs for may reach them: a user their own; another user's
 * only whoever may {@link AccessAction#MANAGE manage} the namespace, as for its members, and the system. Anyone
 * else is refused with {@link AccessDeniedException}. A call that names only the connection is asked about its
 * owner as stored; what the installed tools ask to connect is nobody's. The access plugin decorates the registry's
 * connection service with it ({@link AccessCheck}); OAuth and the tools' connections use the service underneath,
 * as they act for the connection's user whoever the current work runs for.
 */
final class AccessCheckedConnectionService implements ConnectionService {

    private final ConnectionService connectionService;
    private final Supplier<ConnectionRepository> connections;
    private final AccessGuard guard;
    private final ScopeSupplier scope;

    AccessCheckedConnectionService(ConnectionService connectionService, Supplier<ConnectionRepository> connections,
                                   AccessGuard guard, ScopeSupplier scope) {
        this.connectionService = connectionService;
        this.connections = connections;
        this.guard = guard;
        this.scope = scope;
    }

    @Override
    public List<Connection> getConnections(UserId userId, String provider) {
        require(userId);
        return connectionService.getConnections(userId, provider);
    }

    @Override
    public Optional<Connection> resolve(UserId userId, String provider, String key) {
        require(userId);
        return connectionService.resolve(userId, provider, key);
    }

    @Override
    public Optional<Connection> find(UserId userId, ConnectionId id) {
        require(userId);
        return connectionService.find(userId, id);
    }

    @Override
    public Connection add(UserId userId, String provider, String label, Map<String, String> values,
                          Set<String> secretFields) {
        require(userId);
        return connectionService.add(userId, provider, label, values, secretFields);
    }

    @Override
    public Connection attach(UserId userId, String provider, String label, UserCredentials credentials,
                             Map<String, String> settings) {
        require(userId);
        return connectionService.attach(userId, provider, label, credentials, settings);
    }

    @Override
    public Connection replaceCredentials(ConnectionId id, UserCredentials credentials) {
        requireOwner(id);
        return connectionService.replaceCredentials(id, credentials);
    }

    @Override
    public Optional<Connection> update(UserId userId, ConnectionId id, String label, Map<String, String> values,
                                       Set<String> secretFields) {
        require(userId);
        return connectionService.update(userId, id, label, values, secretFields);
    }

    @Override
    public Optional<Connection> rename(UserId userId, ConnectionId id, String label) {
        require(userId);
        return connectionService.rename(userId, id, label);
    }

    @Override
    public boolean setDefault(UserId userId, ConnectionId id) {
        require(userId);
        return connectionService.setDefault(userId, id);
    }

    @Override
    public boolean remove(UserId userId, ConnectionId id) {
        require(userId);
        return connectionService.remove(userId, id);
    }

    @Override
    public void markUnusable(ConnectionId id, ConnectionState state, String detail) {
        requireOwner(id);
        connectionService.markUnusable(id, state, detail);
    }

    @Override
    public void markUsable(ConnectionId id) {
        requireOwner(id);
        connectionService.markUsable(id);
    }

    @Override
    public List<ConnectionSpec> getConnectionSpecs() {
        return connectionService.getConnectionSpecs();
    }

    @Override
    public Optional<ConnectionSpec> findConnectionSpec(String provider) {
        return connectionService.findConnectionSpec(provider);
    }

    @Override
    public Optional<ConnectionTester> findConnectionTester(String provider) {
        return connectionService.findConnectionTester(provider);
    }

    @Override
    public Optional<ConnectionTest> test(UserId userId, ConnectionId id) {
        require(userId);
        return connectionService.test(userId, id);
    }

    @Override
    public int updateSetupNotices(UserId userId, String connectHref) {
        require(userId);
        return connectionService.updateSetupNotices(userId, connectHref);
    }

    /** Asks about the stored owner of {@code id}; a connection that does not exist is left to the call. */
    private void requireOwner(ConnectionId id) {
        connections.get().findById(id).ifPresent(stored -> require(stored.userId()));
    }

    private void require(UserId userId) {
        AccessCheckedUserToolService.requireOwnOrManager(guard, scope.get(), userId);
    }
}
