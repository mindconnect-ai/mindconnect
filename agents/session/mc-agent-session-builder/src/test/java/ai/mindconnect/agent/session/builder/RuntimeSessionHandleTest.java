package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;

class RuntimeSessionHandleTest {

    private final List<String> closedSubscriptions = new ArrayList<>();
    private final List<SessionHandle> told = new ArrayList<>();

    /** A session service whose listen hands out subscriptions that note when they are closed. */
    private final SessionService sessions = (SessionService) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {SessionService.class}, (proxy, method, args) -> {
                if (method.getName().equals("listen")) {
                    String name = "subscription-" + closedSubscriptions.size() + "-" + System.nanoTime();
                    return (Subscription) () -> closedSubscriptions.add(name);
                }
                throw new UnsupportedOperationException(method.getName());
            });

    private final SessionHandle handle = new RuntimeSessionHandle(sessions, null,
            new Session(SessionId.of("s1"), UserId.of("ada"), Optional.empty(),
                    AgentDefinition.of("a", "m"), Map.of(), Instant.EPOCH),
            spec -> null, told::add);

    private static final SessionListener NOBODY = new SessionListener() {
        @Override
        public void event(TurnEvent event) {
        }

        @Override
        public void session(SessionLifecycleEvent event) {
        }
    };

    @Test
    void closing_lets_go_of_every_listener_and_tells_its_holder_once() {
        handle.listen(NOBODY);
        handle.listen(NOBODY);

        handle.close();
        handle.close();

        assertThat(closedSubscriptions).hasSize(2);
        assertThat(told).containsExactly(handle);
    }
}
