package ai.mindconnect.agent.voice.websocket;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.api.service.auth.CurrentUsers;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;
import java.util.Optional;

/**
 * Takes the caller and the scope from the handshake request — the only moment
 * the security context and the request's scope binding exist — and keeps them
 * with the connection. A handshake without an authenticated caller is refused
 * with 401.
 */
public final class VoiceHandshakeInterceptor implements HandshakeInterceptor {

    static final String USER = "mindconnect.voice.user";
    static final String SCOPE = "mindconnect.voice.scope";

    private final CurrentUsers currentUsers;
    private final ScopeSupplier scope;

    public VoiceHandshakeInterceptor(CurrentUsers currentUsers, ScopeSupplier scope) {
        this.currentUsers = currentUsers;
        this.scope = scope;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Map<String, Object> attributes) {
        Optional<UserId> user = currentUsers.current();
        if (user.isEmpty()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(USER, user.get());
        attributes.put(SCOPE, scope.get());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception exception) {
    }
}
