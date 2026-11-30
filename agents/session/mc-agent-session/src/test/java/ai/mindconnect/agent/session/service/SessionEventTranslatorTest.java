package ai.mindconnect.agent.session.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnStatus;

/** A called agent is told of with where it came from, so a client need not look its session up. */
class SessionEventTranslatorTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));
    private static final Session CHILD = new Session(SessionId.of("child"), UserId.of("ada"), null, null,
            Map.of(), Instant.EPOCH);

    private final DefaultSessionStore store = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final List<SessionEvent> told = new CopyOnWriteArrayList<>();
    private final SessionEventHub hub = new SessionEventHub(store, SCOPE, () -> List.of(told::add));

    private SessionStreamEvent started(AgentDefinition agent) {
        told.clear();
        Turn turn = new Turn(TurnId.of("t2"), TurnId.of("t1"), CHILD.id(), agent, TurnStatus.RUNNING,
                List.of(), null, null);
        new SessionEventTranslator(hub, CHILD, turn, List.of(turn.id(), turn.parent())).began();
        return (SessionStreamEvent) told.get(0).typed();
    }

    @Test
    void a_called_agent_is_told_with_its_origin_and_one_of_the_runtimes_without() {
        store.create(CHILD);
        AgentDefinition verifier = new AgentDefinition("verifier", "Verifies.", "You verify.", ModelSettings.NONE,
                List.of(), 5, Map.of());

        assertThat(started(verifier.with(SubAgentToolResolver.ORIGIN, "this project")))
                .isEqualTo(new SessionStreamEvent.SubAgentStarted("verifier", "this project"));
        assertThat(started(verifier)).isEqualTo(new SessionStreamEvent.SubAgentStarted("verifier", null));
    }
}
