package ai.mindconnect.agent.management;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionStatus;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link SessionManagement#getDescendants} walks the children, breadth first, each session once. */
class SessionDescendantsTest {

    private static ManagedSession session(String id) {
        return new ManagedSession(SessionId.of(id), UserId.of("ada"), Optional.empty(), Optional.empty(),
                Optional.empty(), ManagedSession.CHAT, SessionStatus.IDLE,
                SessionDirectories.NONE, Instant.EPOCH, Map.of());
    }

    /** Only {@code children} answers; the default method under test runs as written. */
    private static SessionManagement withChildren(Map<String, List<String>> tree) {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            if (method.getName().equals("getChildren")) {
                return tree.getOrDefault(((SessionId) args[0]).value(), List.of()).stream()
                        .map(SessionDescendantsTest::session).toList();
            }
            throw new UnsupportedOperationException(method.getName());
        };
        return (SessionManagement) Proxy.newProxyInstance(SessionManagement.class.getClassLoader(),
                new Class<?>[]{SessionManagement.class}, handler);
    }

    @Test
    void children_first_then_grandchildren() {
        SessionManagement management = withChildren(Map.of(
                "root", List.of("a", "b"),
                "a", List.of("a1"),
                "b", List.of("b1", "b2")));

        assertThat(management.getDescendants(SessionId.of("root"))).extracting(s -> s.id().value())
                .containsExactly("a", "b", "a1", "b1", "b2");
    }

    @Test
    void a_link_back_up_ends_the_walk_instead_of_looping() {
        SessionManagement management = withChildren(Map.of("root", List.of("a"), "a", List.of("root", "a")));

        assertThat(management.getDescendants(SessionId.of("root"))).extracting(s -> s.id().value())
                .containsExactly("a");
    }

    @Test
    void a_session_without_children_has_no_descendants() {
        assertThat(withChildren(Map.of()).getDescendants(SessionId.of("root"))).isEmpty();
    }
}
