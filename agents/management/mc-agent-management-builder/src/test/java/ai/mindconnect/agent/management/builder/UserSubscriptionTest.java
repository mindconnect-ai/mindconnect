package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.EventType;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.Subscription;

/** One subscription hears every session of its user, and nothing of anybody else's. */
@Timeout(20)
class UserSubscriptionTest {

    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "Helps.", "You help.");
    private static final UserId ADA = UserId.of("ada");
    private static final UserId BOB = UserId.of("bob");

    @TempDir
    Path data;

    private ManagementRuntime runtime;

    @BeforeEach
    void start() {
        runtime = new ManagementRuntimeBuilder().modelGateway(new AnsweringModel()).dataDirectory(data).build();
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
                runtime.sessionRuntime().ask(session, "Hello?");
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

            runtime.sessionRuntime().ask(session, "Hello?");

            awaitDone(open, session.id());
            assertThat(closed).isEmpty();
        }
    }

    private Session open(UserId user) {
        return runtime.sessionRuntime().sessionService().open(SessionSpec.of(user, ASSISTANT));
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
