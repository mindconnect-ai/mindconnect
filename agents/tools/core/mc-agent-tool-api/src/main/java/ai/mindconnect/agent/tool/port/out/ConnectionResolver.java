package ai.mindconnect.agent.tool.port.out;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.tool.domain.ToolConnection;

import java.util.List;
import java.util.Optional;

/**
 * Where the binding decorator looks up whose account a call runs on. The port;
 * the store behind it is {@code mc-credentials}, and a host that keeps no
 * connections binds none of this.
 */
public interface ConnectionResolver {

    /** What {@code userId} attached for {@code provider} — their default first. */
    List<ToolConnection> getConnections(UserId userId, String provider);

    /**
     * The connection a call should use: the one named by {@code key}, or the
     * user's default when {@code key} is null or blank. Empty when they have
     * none — which is a sentence for the model, not an exception.
     */
    Optional<ToolConnection> resolve(UserId userId, String provider, String key);

    /** No connections at all — the default for a host that assembled no store. */
    static ConnectionResolver none() {
        return new ConnectionResolver() {
            @Override public List<ToolConnection> getConnections(UserId userId, String provider) { return List.of(); }
            @Override public Optional<ToolConnection> resolve(UserId userId, String provider, String key) {
                return Optional.empty();
            }
        };
    }
}
