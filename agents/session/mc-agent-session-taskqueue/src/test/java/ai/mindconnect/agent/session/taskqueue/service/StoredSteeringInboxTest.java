package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnStatus;
import ai.mindconnect.agent.session.api.domain.WaitingMessage;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;

/** A turn's steering messages, taken from the store: each once, and none lost at the turn's end. */
class StoredSteeringInboxTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));
    private static final SessionId SESSION = SessionId.of("s1");
    private static final Turn TURN = new Turn(TurnId.of("t1"), null, SESSION, null, TurnStatus.RUNNING,
            List.of(), Optional.empty(), Optional.empty());

    private final SessionStore store = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final StoredSteeringInbox inbox = new StoredSteeringInbox(store, TURN);

    StoredSteeringInboxTest() {
        store.create(new Session(SESSION, UserId.of("ada"), null, null, Map.of(), Instant.now()));
    }

    private void said(String id, TurnId turnId, String text) {
        WaitingMessage message = new WaitingMessage(id, WaitingMessage.Kind.STEERING, turnId, text, Instant.now());
        store.updateSteering(SESSION, steering -> steering.with(message));
    }

    @Test
    void the_messages_of_the_turn_are_handed_over_once_as_marked_user_messages() {
        said("m1", TURN.id(), "Skip vendor C.");
        said("m2", TurnId.of("t2"), "For another turn.");
        said("m3", TURN.id(), "Keep it short.");

        List<TurnMessage> drained = inbox.drain();

        assertThat(drained).extracting(TurnMessage::text).containsExactly("Skip vendor C.", "Keep it short.");
        assertThat(drained).extracting(TurnMessage::id).containsExactly("m1", "m3");
        assertThat(drained).allSatisfy(message -> {
            assertThat(message.type()).isEqualTo(TurnMessage.Type.USER);
            assertThat(message.metadata()).containsEntry(SessionStreamEvent.Steered.STEERING, true);
        });
        assertThat(inbox.drain()).isEmpty();
        assertThat(store.steering(SESSION).waiting()).extracting(WaitingMessage::id).containsExactly("m2");
    }

    @Test
    void a_message_that_came_after_the_last_look_keeps_the_turn_open() {
        said("m1", TURN.id(), "Late, but in time.");

        assertThat(inbox.closeUnlessWaiting()).isFalse();
        assertThat(store.steering(SESSION).accepts(TURN.id())).isTrue();

        inbox.drain();
        assertThat(inbox.closeUnlessWaiting()).isTrue();
        assertThat(store.steering(SESSION).accepts(TURN.id())).isFalse();
    }

    @Test
    void a_turn_that_broke_off_drops_what_waited_for_it() {
        said("m1", TURN.id(), "Never read.");

        inbox.discard();

        assertThat(store.steering(SESSION).waiting()).isEmpty();
        assertThat(store.steering(SESSION).accepts(TURN.id())).isFalse();
    }
}
