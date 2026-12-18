package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;

class RuntimeSessionHandleTest {

    private final List<String> closedSubscriptions = new ArrayList<>();
    private final List<SessionHandle> held = new ArrayList<>();
    private final List<SessionHandle> letGo = new ArrayList<>();
    private boolean ownerClosed;

    /** An owner that notes what it is told. */
    private final RuntimeSessionHandle.Owner owner = new RuntimeSessionHandle.Owner() {
        @Override
        public void hold(SessionHandle handle) {
            held.add(handle);
        }

        @Override
        public void letGo(SessionHandle handle) {
            letGo.add(handle);
        }

        @Override
        public boolean isClosed() {
            return ownerClosed;
        }
    };

    /** A session service whose listen hands out subscriptions that note when they are closed. */
    private final SessionService sessions = (SessionService) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {SessionService.class}, (proxy, method, args) -> {
                if (method.getName().equals("listen")) {
                    String name = "subscription-" + closedSubscriptions.size() + "-" + System.nanoTime();
                    return (Subscription) () -> closedSubscriptions.add(name);
                }
                throw new UnsupportedOperationException(method.getName());
            });

    private final SessionHandle handle = new RuntimeSessionHandle(sessions, null, SessionId.of("s1"), spec -> null, owner);

    private static final SessionListener NOBODY = new SessionListener() {
        @Override
        public void onEvent(TurnEvent event) {
        }

        @Override
        public void onEvent(SessionLifecycleEvent event) {
        }
    };

    @Test
    void closing_lets_go_of_every_listener_and_tells_its_owner_once() {
        handle.listen(NOBODY);
        handle.listen(NOBODY);

        handle.close();
        handle.close();

        assertThat(closedSubscriptions).hasSize(2);
        assertThat(letGo).containsExactly(handle);
    }

    @Test
    void the_owner_holds_the_handle_from_its_first_listener_on_and_not_before() {
        assertThat(held).as("opened, nothing to let go of").isEmpty();

        handle.listen(NOBODY);
        handle.listen(NOBODY);

        assertThat(held).containsExactly(handle);
    }

    @Test
    void a_closed_subscription_is_closed_once_and_the_owner_lets_go_of_a_handle_that_keeps_none() {
        Subscription first = handle.listen(NOBODY);
        Subscription second = handle.listen(NOBODY);

        first.close();
        first.close();
        assertThat(closedSubscriptions).hasSize(1);
        assertThat(letGo).as("one listener still in place").isEmpty();

        second.close();
        handle.close();

        assertThat(closedSubscriptions).hasSize(2);
        assertThat(held).containsExactly(handle);
        assertThat(letGo).as("after the last listener; closing has nothing more to let go of").containsExactly(handle);
    }

    @Test
    void a_handle_its_owner_never_held_is_closed_with_the_owner() {
        ownerClosed = true;

        assertThatThrownBy(() -> handle.listen(NOBODY)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(handle::getWaitingMessages).isInstanceOf(IllegalStateException.class);
        assertThat(handle.sessionId()).isEqualTo(SessionId.of("s1"));
        assertThat(held).isEmpty();
    }
}
