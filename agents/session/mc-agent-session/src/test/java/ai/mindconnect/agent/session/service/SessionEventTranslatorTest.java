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
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.loop.service.SubAgentToolResolver;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionListener;

/**
 * A called agent is told of with where it came from, so a client need not look its session up; what
 * the loop reports is told as an event, but for the pieces of a message, which are told as pieces.
 */
class SessionEventTranslatorTest {

    private static final ScopeSupplier SCOPE = ScopeSupplier.withHome(new Namespace("test"));
    private static final Session CHILD = new Session(SessionId.of("child"), UserId.of("ada"), Optional.empty(), null,
            Map.of(), Instant.EPOCH);

    private final DefaultSessionStore store = new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
            new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    private final List<TurnEvent> told = new CopyOnWriteArrayList<>();
    private final List<TurnDelta> pieces = new CopyOnWriteArrayList<>();
    private final SessionListener contributed = new SessionListener() {
        @Override
        public void onEvent(TurnEvent event) {
            told.add(event);
        }

        @Override
        public void onDelta(TurnDelta delta) {
            pieces.add(delta);
        }

        @Override
        public void onEvent(SessionLifecycleEvent event) {
        }
    };
    private final SessionEventHub hub = new SessionEventHub(store, SCOPE,
            new SessionEventHub.Contributed(() -> List.of(contributed), List::of), List::of);

    private SessionStreamEvent started(AgentDefinition agent) {
        told.clear();
        new SessionEventTranslator(hub, CHILD, TurnId.of("t2"), Optional.of(TurnId.of("t1")), agent,
                List.of(TurnId.of("t2"), TurnId.of("t1")), Optional.of(TurnId.of("t1")))
                .began();
        return (SessionStreamEvent) told.get(0).event();
    }

    @Test
    void a_called_agent_is_told_with_its_origin_and_one_of_the_runtimes_without() {
        store.insert(CHILD);
        AgentDefinition verifier = AgentDefinition.of("verifier", "any")
                .withDescription("Verifies.")
                .withInstructions("You verify.")
                .withMaxRounds(5);

        assertThat(started(verifier.withMetadata(SubAgentToolResolver.ORIGIN, "this project")))
                .isEqualTo(new SessionStreamEvent.SubAgentStarted("verifier", Optional.of("this project")));
        assertThat(started(verifier)).isEqualTo(new SessionStreamEvent.SubAgentStarted("verifier", Optional.empty()));
    }

    @Test
    void a_called_agent_that_broke_off_is_told_as_done_with_its_status_and_why() {
        store.insert(CHILD);
        AgentDefinition verifier = AgentDefinition.of("verifier", "any").withDescription("Verifies.");
        SessionEventTranslator translator = new SessionEventTranslator(hub, CHILD, TurnId.of("t2"),
                Optional.of(TurnId.of("t1")), verifier, List.of(TurnId.of("t2"), TurnId.of("t1")),
                Optional.of(TurnId.of("t1")));
        told.clear();

        translator.ended(new Turn(TurnId.of("t2"), Optional.of(TurnId.of("t1")), CHILD.id(), verifier,
                TurnStatus.FAILED, List.of(), Optional.empty(),
                Optional.of(new TurnFailure(TurnFailure.Kind.RATE_LIMITED, "rate limited"))));

        assertThat(told).extracting(TurnEvent::event).containsExactly(
                new SessionStreamEvent.SubAgentDone("verifier", TurnStatus.FAILED, null, "rate limited"));
    }

    @Test
    void what_a_turn_asks_is_told_under_the_id_of_the_call_that_waits() {
        store.insert(CHILD);
        SessionEventTranslator translator = new SessionEventTranslator(hub, CHILD, TurnId.of("t2"), Optional.empty(),
                null, List.of(TurnId.of("t2")), Optional.empty());

        translator.interrupted(new Interruption(TurnId.of("t2"), SessionId.of("child"), Interruption.TOOL_APPROVAL,
                ToolCall.of("c1", "bash", Map.of()), Map.of(), null, null));
        translator.interrupted(new Interruption(TurnId.of("t2"), SessionId.of("child"), Interruption.USER_INPUT,
                ToolCall.of("c2", "ask_user", Map.of()), Map.of(Interruption.QUESTION, "Which one?"), null, null));

        assertThat(told).extracting(TurnEvent::event).containsExactly(
                new TurnInterruptionEvent.ApprovalRequested("c1", "bash", Map.of(), SessionId.of("child"), TurnId.of("t2"), true),
                new TurnInterruptionEvent.InputRequested("c2", Interruption.USER_INPUT, "ask_user",
                        Map.of(Interruption.QUESTION, "Which one?")));
        assertThat(told.get(0).details()).containsEntry("callId", "c1").doesNotContainKey("requestId");
    }

    @Test
    void text_and_thinking_are_told_as_pieces_and_never_as_events_and_the_whole_message_as_an_event() {
        store.insert(CHILD);
        SessionEventTranslator translator = new SessionEventTranslator(hub, CHILD, TurnId.of("t2"),
                Optional.of(TurnId.of("t1")), null, List.of(TurnId.of("t2"), TurnId.of("t1")), Optional.of(TurnId.of("t1")));

        translator.report(new TurnStreamEvent.AskingLlm());
        translator.report(new TurnStreamEvent.Thinking("hm"));
        translator.report(new TurnStreamEvent.TextDelta("Hel"));
        translator.report(new TurnStreamEvent.TextDelta("lo."));
        translator.report(new TurnStreamEvent.MessageWritten(TurnMessage.assistant("Hello.")));

        assertThat(pieces).containsExactly(
                new TurnDelta(TurnDelta.Kind.THINKING, CHILD.id(), TurnId.of("t2"), Optional.of(TurnId.of("t1")), "hm"),
                new TurnDelta(TurnDelta.Kind.TEXT, CHILD.id(), TurnId.of("t2"), Optional.of(TurnId.of("t1")), "Hel"),
                new TurnDelta(TurnDelta.Kind.TEXT, CHILD.id(), TurnId.of("t2"), Optional.of(TurnId.of("t1")), "lo."));
        assertThat(pieces).allMatch(TurnDelta::ofSubAgent);
        assertThat(told).extracting(TurnEvent::kind).containsExactly("asking_llm", "message");
    }
}
