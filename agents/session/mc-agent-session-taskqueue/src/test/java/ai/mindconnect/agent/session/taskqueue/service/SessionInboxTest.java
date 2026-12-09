package ai.mindconnect.agent.session.taskqueue.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.service.TurnAcceptor;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import ai.mindconnect.taskqueue.memory.InMemorySharedStateStore;
import ai.mindconnect.taskqueue.memory.InMemoryTaskStore;

/** What waits in a session: a follow-up withdrawn while its worker looks at its place in line is gone at once. */
class SessionInboxTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));
    private static final SessionId SESSION = SessionId.of("s1");
    private static final AgentDefinition AGENT = AgentDefinition.builder()
            .name("assistant")
            .description("Helps.")
            .instructions("You help.")
            .model("any")
            .maxRounds(5)
            .build();

    private final InMemoryTaskStore tasks = new InMemoryTaskStore();
    private final LocalTaskQueue queue = new LocalTaskQueue(tasks);
    private final SessionTurnOrder order = new SessionTurnOrder(new InMemorySharedStateStore(), SCOPE);
    private final SessionStore sessions = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final TurnTaskMapper turns = new TurnTaskMapper(queue, SCOPE, order, new JsonMapperFactory(List.of()).create(),
            sessions);
    private final SessionInbox inbox = new SessionInbox(sessions, queue, turns);

    @AfterEach
    void close() {
        queue.close();
    }

    @Test
    void a_follow_up_withdrawn_while_its_worker_runs_no_longer_waits() {
        sessions.create(new Session(SESSION, UserId.of("ada"), Optional.empty(), null, Map.of(), Instant.now()));
        submit("t1", "Compare the vendors.");
        submit("t2", "Then summarise it.");
        // Both are claimed: the first runs its turn, the second's worker looks whether its way is free.
        tasks.claimNext(Set.of(TurnTaskMapper.TYPE));
        tasks.claimNext(Set.of(TurnTaskMapper.TYPE));
        assertThat(inbox.waitingMessages(SESSION)).extracting(message -> message.text()).containsExactly("Then summarise it.");

        assertThat(inbox.withdrawAll(SESSION)).isEqualTo(1);

        assertThat(inbox.waitingMessages(SESSION)).isEmpty();
    }

    private void submit(String turnId, String text) {
        Turn turn = new Turn(TurnId.of(turnId), Optional.empty(), SESSION, AGENT, TurnStatus.QUEUED, List.of(),
                Optional.empty(), Optional.empty());
        turns.submit(new TurnAcceptor.Accepted(turn, TurnMessage.user(text)), order.enqueue(SESSION, turn.id()),
                Optional.empty());
    }
}
