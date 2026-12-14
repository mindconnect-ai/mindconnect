package ai.mindconnect.agent.voice.websocket;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;
import java.util.Optional;

/**
 * Takes the scope and its user from the handshake request — the only moment
 * the request's scope binding exists — and keeps them with the connection. A
 * handshake whose scope has no user is refused with 401.
 */
public final class VoiceHandshakeInterceptor implements HandshakeInterceptor {

    static final String USER = "mindconnect.voice.user";
    static final String SCOPE = "mindconnect.voice.scope";

    private final ManagementRuntime runtime;

    public VoiceHandshakeInterceptor(ManagementRuntime runtime) {
        this.runtime = runtime;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler handler, Map<String, Object> attributes) {
        Scope current = runtime.scope();
        Optional<UserId> user = current.userIfAny();
        if (user.isEmpty()) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        attributes.put(USER, user.get());
        attributes.put(SCOPE, current);
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler handler, Exception exception) {
    }
}
