package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.admin.ui.shell.TaskBoardLiveParticipant;
import ai.mindconnect.agent.chat.ui.session.SessionEventLiveParticipant;
import ai.mindconnect.agent.ui.shared.LiveParticipant;
import ai.mindconnect.agent.ui.shared.LiveRequest;
import ai.mindconnect.agent.admin.task.TaskMonitor;
import ai.mindconnect.agent.admin.ui.shell.UserStream;
import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ai.mindconnect.ui.endpoint.UiEventSink;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The wire side of the user's stream, through a capturing emitter: the
 * connection is committed before anything happens, a task transition lands
 * as a {@code patch} frame rendered for the attached user, and a user event
 * lands as a {@code user} frame — on that user's connection only.
 */
class UserStreamTest {

    private static final SessionId ALICE_SESSION = SessionId.random();

    private LocalTaskQueue queue;
    private TaskMonitor monitor;
    /** The sessions of the installation: what changes about one is what its user's stream tells. */
    private ai.mindconnect.agent.management.port.in.SessionManagement sessions;
    private UserStream stream;
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    /** Records every event as the SSE text it would put on the wire. */
    private static final class CapturingEmitter implements UiEventSink {
        final List<String> frames = new CopyOnWriteArrayList<>();
        final CountDownLatch patchArrived = new CountDownLatch(1);
        final CountDownLatch userArrived = new CountDownLatch(1);
        final List<Runnable> whenClosed = new CopyOnWriteArrayList<>();

        @Override
        public void send(String event, Object data) {
            record(UiEventSink.frame(event, null, data));
        }

        @Override
        public void send(String event, long id, Object data) {
            record(UiEventSink.frame(event, id, data));
        }

        private void record(String frame) {
            frames.add(frame);
            if (frame.contains("event: patch")) patchArrived.countDown();
            if (frame.contains("event: user")) userArrived.countDown();
        }

        @Override
        public void heartbeat() {
            frames.add(UiEventSink.HEARTBEAT_FRAME);
        }

        @Override
        public void close() {
            whenClosed.forEach(Runnable::run);
        }

        @Override
        public void onClose(Runnable whenClosed) {
            this.whenClosed.add(whenClosed);
        }
    }

    @BeforeEach
    void setUp() {
        queue = new LocalTaskQueue(new ai.mindconnect.taskqueue.memory.InMemoryTaskStore());
        queue.register("turn", ctx -> {
            started.countDown();
            try {
                while (!ctx.cancelRequested() && !release.await(20, TimeUnit.MILLISECONDS)) {
                    // spin on the cooperative flag
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return TaskOutcome.done("ok");
        });
        monitor = new TaskMonitor(queue, TaskMonitorTest.runtime(TaskMonitorTest.alicesSession(ALICE_SESSION,
                ScopeSupplier.withHome(new ai.mindconnect.agent.scope.Namespace("test"))), TaskMonitorTest.AS_ROOT));
        var stored = new InMemorySessionRepository(ScopeSupplier.local());
        var messages = new InMemorySessionMessageRepository(ScopeSupplier.local(), java.time.Clock.systemUTC());
        sessions = new ai.mindconnect.agent.management.service.RepositorySessionManagement(stored,
                new DefaultSessionStore(stored, messages),
                new ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository(ScopeSupplier.local()),
                ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy.unrestricted(),
                LifecycleWithoutRuntime.over(stored), ScopeSupplier.local());
        stream = stream(monitor, user -> Optional.empty());
    }

    /** The stream as the admin UI assembles it: it knows its participants and nothing of what they tell. */
    private UserStream stream(TaskMonitor board,
                              java.util.function.Function<UserId, Optional<ai.mindconnect.agent.scope.Namespace>> lastChosen) {
        return new UserStream(() -> List.of(new TaskBoardLiveParticipant(board, lastChosen),
                new SessionEventLiveParticipant(sessions)), new ObjectMapper());
    }

    private static LiveRequest viewing(String user, ai.mindconnect.agent.scope.Namespace namespace) {
        return new LiveRequest(UserId.of(user), ai.mindconnect.agent.scope.Scope.of(namespace, UserId.of(user)));
    }

    @Test
    void theStreamAttachesEveryParticipantWhenAPageOpensItAndLetsEachGoWhenThePageCloses() {
        var attached = new java.util.ArrayList<String>();
        LiveParticipant first = (request, page) -> {
            attached.add("first for " + request.user().value());
            page.send("greeting", Map.of("from", "first"));
            return () -> attached.add("first let go");
        };
        LiveParticipant second = (request, page) -> {
            attached.add("second for " + request.user().value());
            return () -> attached.add("second let go");
        };
        try (var plain = new UserStream(() -> List.of(first, second), new ObjectMapper())) {
            var emitter = new CapturingEmitter();
            plain.attach(emitter, viewing("alice", ai.mindconnect.agent.scope.Namespace.DEFAULT));

            assertThat(attached).containsExactly("first for alice", "second for alice");
            assertThat(emitter.frames).anyMatch(frame -> frame.contains("event: greeting")
                    && frame.contains("{\"from\":\"first\"}"));

            emitter.close();
            assertThat(attached).contains("first let go", "second let go");
            assertThat(plain.subscriberCount()).isZero();
        }
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        stream.close();
        monitor.shutdown();
        queue.close();
    }

    @Test
    void theConnectionIsCommittedBeforeAnythingHappens() {
        var emitter = new CapturingEmitter();
        stream.attach(emitter, viewing("alice", new ai.mindconnect.agent.scope.Namespace("test")));

        assertThat(emitter.frames).hasSize(1);
        assertThat(emitter.frames.get(0)).isEqualTo(UiEventSink.HEARTBEAT_FRAME);
        assertThat(stream.subscriberCount()).isEqualTo(1);

        emitter.close();
        assertThat(stream.subscriberCount()).as("a stream that ends detaches").isZero();
    }

    @Test
    void aTaskTransitionBecomesAPatchFrameRenderedForTheAttachedUser() throws Exception {
        var emitter = new CapturingEmitter();
        stream.attach(emitter, viewing("alice", new ai.mindconnect.agent.scope.Namespace("test")));

        String id = queue.submit(TaskSubmission.of("turn",
                Map.of("sessionId", ALICE_SESSION.value(), "agent", Map.of("name", "Scout"))));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(emitter.patchArrived.await(5, TimeUnit.SECONDS)).isTrue();

        String frame = emitter.frames.stream().filter(f -> f.contains("event: patch")).findFirst().orElseThrow();
        assertThat(frame).contains("\"targetId\":\"" + TaskMonitor.CHANNEL_ID + "\"");
        assertThat(frame).contains("task-" + id);
        // rendered for alice: her task carries its Cancel
        assertThat(frame).contains("/admin/tasks/" + id + "/cancel");
    }

    @Test
    void theBoardFollowsTheNamespaceTheViewerMayStillWorkIn() throws Exception {
        var remembered = new java.util.concurrent.atomic.AtomicReference<>(Optional.of(new ai.mindconnect.agent.scope.Namespace(
                "acme")));
        var namespaced = stream(monitor, user -> remembered.get());
        try {
            var emitter = new CapturingEmitter();
            namespaced.attach(emitter, viewing("alice", ai.mindconnect.agent.scope.Namespace.DEFAULT));

            String acme = queue.submit(TaskSubmission.of("turn", Map.of(
                    "sessionId", ALICE_SESSION.value(), "agent", Map.of("name", "Scout"),
                    "namespace", "acme")));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(emitter.patchArrived.await(5, TimeUnit.SECONDS)).isTrue();
            String frame = emitter.frames.stream().filter(f -> f.contains("event: patch")).reduce((a, b) -> b).orElseThrow();
            assertThat(frame).as("in acme, alice sees her acme task").contains("task-" + acme);

            // she was removed from acme: the remembered choice no longer counts, the board is the default namespace's
            remembered.set(Optional.empty());
            emitter.frames.clear();
            String other = queue.submit(TaskSubmission.of("turn", Map.of(
                    "sessionId", ALICE_SESSION.value(), "agent", Map.of("name", "Scout"),
                    "namespace", "other")));
            waitForFrames(emitter, 1);
            String next = emitter.frames.stream().filter(f -> f.contains("event: patch")).reduce((a, b) -> b).orElseThrow();
            assertThat(next).doesNotContain("task-" + acme).doesNotContain("task-" + other);
        } finally {
            namespaced.close();
        }
    }

    private static void waitForFrames(CapturingEmitter emitter, int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (emitter.frames.stream().filter(f -> f.contains("event: patch")).count() < count
                && System.currentTimeMillis() < deadline) {
            Thread.sleep(20);
        }
    }

    @Test
    void onAStrictServerAStreamAttachedInARequestKeepsHearingTheBoardAndTheUsersSessions() throws Exception {
        var scope = ScopeSupplier.strict();
        var namespace = new ai.mindconnect.agent.scope.Namespace("test");
        TaskMonitor strictMonitor = new TaskMonitor(queue, TaskMonitorTest.runtime(TaskMonitorTest.alicesSession(ALICE_SESSION,
                ScopeSupplier.withHome(namespace)), registry -> registry.provide(ScopeSupplier.class, () -> scope)));
        var strictStream = stream(strictMonitor, user -> Optional.empty());
        try {
            var emitter = new CapturingEmitter();
            scope.runIn(ai.mindconnect.agent.scope.Scope.of(namespace, UserId.of("alice")),
                    () -> strictStream.attach(emitter, viewing("alice", namespace)));

            String id = queue.submit(TaskSubmission.of("turn",
                    Map.of("sessionId", ALICE_SESSION.value(), "agent", Map.of("name", "Scout"))));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(emitter.patchArrived.await(5, TimeUnit.SECONDS)).as("the turn start reaches the board").isTrue();
            assertThat(emitter.frames.stream().filter(f -> f.contains("event: patch")).reduce((a, b) -> b).orElseThrow())
                    .contains("task-" + id);

            ai.mindconnect.agent.loop.domain.AgentDefinition helper =
                    ai.mindconnect.agent.loop.domain.AgentDefinition.of("helper", "any")
                            .withDescription("Helps.").withInstructions("You help.").withMaxRounds(5);
            sessions.createSession(ai.mindconnect.agent.session.domain.SessionSpec.of(UserId.of("alice"), helper));
            assertThat(emitter.userArrived.await(5, TimeUnit.SECONDS)).as("her sessions still reach her").isTrue();
            assertThat(strictStream.subscriberCount()).as("the stream still gets its heartbeats").isEqualTo(1);
        } finally {
            strictStream.close();
            strictMonitor.shutdown();
        }
    }

    @Test
    void aFailureWhileTellingThePageEndsItsStreamSoTheBrowserReconnects() throws Exception {
        var failing = stream(monitor, user -> {
            throw new IllegalStateException("broken");
        });
        try {
            var emitter = new CapturingEmitter();
            failing.attach(emitter, viewing("alice", new ai.mindconnect.agent.scope.Namespace("test")));
            var ended = new CountDownLatch(1);
            emitter.onClose(ended::countDown);

            queue.submit(TaskSubmission.of("turn",
                    Map.of("sessionId", ALICE_SESSION.value(), "agent", Map.of("name", "Scout"))));

            assertThat(ended.await(5, TimeUnit.SECONDS)).as("the page's stream is closed, not left silent").isTrue();
            assertThat(failing.subscriberCount()).isZero();
        } finally {
            failing.close();
        }
    }

    @Test
    void aUserEventBecomesAUserFrameOnThatUsersConnectionOnly() throws Exception {
        var alice = new CapturingEmitter();
        var bob = new CapturingEmitter();
        stream.attach(alice, viewing("alice", new ai.mindconnect.agent.scope.Namespace("test")));
        stream.attach(bob, viewing("bob", new ai.mindconnect.agent.scope.Namespace("test")));

        ai.mindconnect.agent.loop.domain.AgentDefinition helper =
                ai.mindconnect.agent.loop.domain.AgentDefinition.of("helper", "any")
                        .withDescription("Helps.")
                        .withInstructions("You help.")
                        .withMaxRounds(5);
        SessionId opened = sessions.createSession(
                ai.mindconnect.agent.session.domain.SessionSpec.of(UserId.of("alice"), helper)).id();
        assertThat(alice.userArrived.await(5, TimeUnit.SECONDS)).isTrue();

        String frame = alice.frames.stream().filter(f -> f.contains("event: user")).findFirst().orElseThrow();
        assertThat(frame).contains("\"type\":\"session_started\"");
        assertThat(frame).contains("\"sessionId\":\"" + opened.value() + "\"");
        assertThat(frame).contains("\"sessionType\":\"chat\"");
        assertThat(bob.frames).noneMatch(f -> f.contains("event: user"));
    }
}
