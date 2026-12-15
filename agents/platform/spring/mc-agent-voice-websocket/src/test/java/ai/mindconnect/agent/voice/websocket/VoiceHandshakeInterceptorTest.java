package ai.mindconnect.agent.voice.websocket;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.server.ServerHttpResponse;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The handshake takes its caller from the scope the request filter bound: a scope with a user opens the connection
 * for that user, one without a user is refused with 401 before anything is kept.
 */
class VoiceHandshakeInterceptorTest {

    private static final Namespace ACME = new Namespace("acme");

    private final AtomicReference<HttpStatusCode> status = new AtomicReference<>();
    private final Map<String, Object> attributes = new HashMap<>();

    @Test
    void theUserOfTheBoundScopeOpensTheConnection() {
        Scope alices = Scope.of(ACME, UserId.of("alice"));

        boolean opened = new VoiceHandshakeInterceptor(actingFor(alices))
                .beforeHandshake(null, response(), null, attributes);

        assertThat(opened).isTrue();
        assertThat(status.get()).isNull();
        assertThat(attributes).containsEntry(VoiceHandshakeInterceptor.USER, UserId.of("alice"))
                .containsEntry(VoiceHandshakeInterceptor.SCOPE, alices);
    }

    @Test
    void aScopeWithoutAUserIsRefusedWith401() {
        ManagementRuntime nobody = actingFor(Scope.of(ACME));

        boolean opened = new VoiceHandshakeInterceptor(nobody).beforeHandshake(null, response(), null, attributes);

        assertThat(opened).isFalse();
        assertThat(status.get().value()).isEqualTo(401);
        assertThat(attributes).isEmpty();
    }

    /** A runtime that answers only who it acts for. */
    private ManagementRuntime actingFor(Scope scope) {
        return (ManagementRuntime) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ManagementRuntime.class}, (proxy, method, args) -> {
                    if (method.getName().equals("scope")) {
                        return scope;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private ServerHttpResponse response() {
        return (ServerHttpResponse) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{ServerHttpResponse.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setStatusCode")) {
                        status.set((HttpStatusCode) args[0]);
                    }
                    return null;
                });
    }
}
