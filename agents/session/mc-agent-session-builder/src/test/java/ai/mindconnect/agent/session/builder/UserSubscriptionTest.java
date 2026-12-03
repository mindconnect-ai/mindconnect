package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.Subscription;

/** One subscription hears every session of its user, and nothing of anybody else's. */
@Timeout(20)
class UserSubscriptionTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "Helps.", "You help.");
    private static final UserId ADA = UserId.of("ada");
    private static final UserId BOB = UserId.of("bob");

    /** Answers every call the same, the background call for a title too. */
    private static final ModelGateway MODEL = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt,
                             TurnEventListener events, BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Answered.")), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    private SessionRuntime runtime;

    @BeforeEach
    void start() {
        runtime = new SessionRuntimeBuilder().modelGateway(MODEL).build();
    }

    @AfterEach
    void stop() {
        runtime.close();
    }

    @Test
    void a_users_subscription_hears_two_sessions_and_one_opened_after_it_but_not_another_users() throws InterruptedException {
        Session first = open(ADA);
        Session second = open(ADA);
        List<SessionEvent> heard = new CopyOnWriteArrayList<>();
        try (Subscription subscription = runtime.subscribe(ADA, heard::add)) {
            Session later = open(ADA);
            Session bobs = open(BOB);
            for (Session session : List.of(first, second, later, bobs)) {
                runtime.ask(session.id(), "Hello?");
            }

            awaitDone(heard, first.id(), second.id(), later.id());
            assertThat(heard).extracting(SessionEvent::sessionId).doesNotContain(bobs.id());
        }
    }

    @Test
    void a_closed_subscription_hears_nothing_more() throws InterruptedException {
        Session session = open(ADA);
        List<SessionEvent> closed = new CopyOnWriteArrayList<>();
        List<SessionEvent> open = new CopyOnWriteArrayList<>();
        try (Subscription witness = runtime.subscribe(ADA, open::add)) {
            runtime.subscribe(ADA, closed::add).close();

            runtime.ask(session.id(), "Hello?");

            awaitDone(open, session.id());
            assertThat(closed).isEmpty();
        }
    }

    private Session open(UserId user) {
        return runtime.open(SessionSpec.of(user, ASSISTANT));
    }

    /** Waits until a turn of each session has been heard to end; the listener hears on a thread of its own. */
    private static void awaitDone(List<SessionEvent> heard, SessionId... sessions) throws InterruptedException {
        for (SessionId session : sessions) {
            while (heard.stream().noneMatch(event -> event.sessionId().equals(session) && event.is(EventType.DONE))) {
                Thread.sleep(10);
            }
        }
    }
}
