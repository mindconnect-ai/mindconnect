package ai.mindconnect.agent.session.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;

/** A called agent is told of with where it came from, so a client need not look its session up. */
class SessionEventTranslatorTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));
    private static final Session CHILD = new Session(SessionId.of("child"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);

    private final DefaultSessionStore store = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final List<SessionEvent> told = new CopyOnWriteArrayList<>();
    private final SessionEventHub hub = new SessionEventHub(store, SCOPE, () -> List.of(told::add));

    private SessionStreamEvent started(AgentDefinition agent) {
        told.clear();
        Turn turn = new Turn(TurnId.of("t2"), Optional.of(TurnId.of("t1")), CHILD.id(), agent, TurnStatus.RUNNING,
                List.of(), Optional.empty(), Optional.empty());
        new SessionEventTranslator(hub, CHILD, turn, List.of(turn.id(), turn.parentId().orElseThrow()), turn.parentId())
                .began();
        return (SessionStreamEvent) told.get(0).event();
    }

    @Test
    void a_called_agent_is_told_with_its_origin_and_one_of_the_runtimes_without() {
        store.create(CHILD);
        AgentDefinition verifier = new AgentDefinition("verifier", "Verifies.", "You verify.", ModelSettings.NONE,
                List.of(), 5, Map.of());

        assertThat(started(verifier.withMetadata(SubAgentToolResolver.ORIGIN, "this project")))
                .isEqualTo(new SessionStreamEvent.SubAgentStarted("verifier", Optional.of("this project")));
        assertThat(started(verifier)).isEqualTo(new SessionStreamEvent.SubAgentStarted("verifier", Optional.empty()));
    }

    @Test
    void what_a_turn_asks_is_told_under_the_id_of_the_call_that_waits() {
        store.create(CHILD);
        Turn turn = new Turn(TurnId.of("t2"), Optional.empty(), CHILD.id(), null, TurnStatus.INTERRUPTED, List.of(), Optional.empty(), Optional.empty());
        SessionEventTranslator translator = new SessionEventTranslator(hub, CHILD, turn, List.of(turn.id()), Optional.empty());

        translator.interrupted(List.of(
                new Interruption(TurnId.of("t2"), SessionId.of("child"), Interruption.TOOL_APPROVAL, ToolCall.of("c1", "bash", Map.of()),
                        Map.of()),
                new Interruption(TurnId.of("t2"), SessionId.of("child"), Interruption.USER_INPUT, ToolCall.of("c2", "ask_user", Map.of()),
                        Map.of(Interruption.QUESTION, "Which one?"))));

        assertThat(told).extracting(SessionEvent::event).containsExactly(
                new TurnInterruptionEvent.ApprovalRequested("c1", "bash", Map.of(), SessionId.of("child"), TurnId.of("t2"), true),
                new TurnInterruptionEvent.InputRequested("c2", Interruption.USER_INPUT, "ask_user",
                        Map.of(Interruption.QUESTION, "Which one?")));
        assertThat(told.get(0).details()).containsEntry("requestId", "c1").containsEntry("callId", "c1");
    }
}
