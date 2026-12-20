package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.admin.task.TaskMonitor;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import ai.mindconnect.agent.admin.LifecycleWithoutRuntime;
import ai.mindconnect.agent.admin.RegistryRuntime;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.admin.task.TaskMonitor.CancelResult;
import ai.mindconnect.agent.admin.task.TaskMonitor.Snapshot;
import ai.mindconnect.agent.admin.task.TaskMonitor.TaskEntry;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.management.service.RepositorySessionManagement;
import ai.mindconnect.agent.management.adapter.memory.InMemoryAgentRepository;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.management.port.out.SessionDirectoryPolicy;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.service.DefaultSessionStore;
import ai.mindconnect.namespace.adapter.memory.InMemoryNamespaceRepository;
import ai.mindconnect.namespace.port.in.NamespaceService;
import ai.mindconnect.namespace.service.DefaultNamespaceService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.taskqueue.TaskOutcome;
import ai.mindconnect.taskqueue.TaskStatus;
import ai.mindconnect.taskqueue.TaskSubmission;
import ai.mindconnect.taskqueue.local.LocalTaskQueue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The monitor against a real {@link LocalTaskQueue}: a task that runs for
 * someone shows up under their name, only they may cancel it, and the
 * cancel reaches the worker. A transition on the queue ends as one snapshot
 * for every subscriber; the wire side of that is {@link UserStreamTest}'s.
 */
class TaskMonitorTest {

    /** The engine's turn task, as {@code SessionTask} reads it. */
    private static final String TURN = "turn";
    private static final Map<String, Object> SCOUT = Map.of("name", "Scout");
    private static final SessionId ALICE_SESSION = SessionId.random();

    private LocalTaskQueue queue;
    private TaskMonitor monitor;
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void setUp() {
        queue = new LocalTaskQueue(new ai.mindconnect.taskqueue.memory.InMemoryTaskStore());
        // A stand-in for the agent turn: blocks until released or cancelled,
        // so the task is observably RUNNING while the test looks at it.
        queue.register(TURN, ctx -> {
            started.countDown();
            try {
                while (!ctx.cancelRequested() && !release.await(20, TimeUnit.MILLISECONDS)) {
                    // spin on the cooperative flag
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            // Where a finished turn keeps how many rounds it took.
            ctx.updateState(Map.of("outcome", Map.of("rounds", 3)));
            return TaskOutcome.done("ok");
        });

        monitor = new TaskMonitor(queue, runtime(alicesSession(ALICE_SESSION, ScopeSupplier.withHome(new Namespace("test"))),
                AS_ROOT));
    }

    @AfterEach
    void tearDown() {
        release.countDown();
        monitor.shutdown();
        queue.close();
    }

    /** Sessions with Alice's chat "Alice asks" in the namespace current when they are made. */
    static SessionManagement alicesSession(SessionId alices, ScopeSupplier namespaces) {
        var sessions = new InMemorySessionRepository(namespaces);
        var messages = new InMemorySessionMessageRepository(ScopeSupplier.withHome(new Namespace("test")),
                java.time.Clock.systemUTC());
        SessionManagement management = new RepositorySessionManagement(sessions, new DefaultSessionStore(sessions, messages),
                new InMemoryAgentRepository(namespaces), SessionDirectoryPolicy.unrestricted(),
                LifecycleWithoutRuntime.over(sessions), ScopeSupplier.local());
        new DefaultSessionStore(sessions, messages).insert(new Session(
                alices,
                UserId.of("alice"), Optional.empty(),
                AgentDefinition.of("Scout", "any")
                        .withDescription("A test agent")
                        .withInstructions("prompt")
                        .withMaxRounds(5),
                Map.of(ManagedSession.TITLE, "Alice asks"), Instant.now()));
        return management;
    }

    /** A runtime over {@code sessions} and what {@code more} puts in its registry. */
    static LocalManagementRuntime runtime(SessionManagement sessions, Consumer<PluginRegistry> more) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(SessionManagement.class, () -> sessions);
        more.accept(registry);
        registry.start();
        return RegistryRuntime.over(registry);
    }

    private String submitTurn() {
        return queue.submit(TaskSubmission.of(TURN, Map.of("sessionId", ALICE_SESSION.value(), "agent", SCOUT)));
    }

    @Test
    void aRunningTurnIsListedUnderItsAgentAndOwner() throws Exception {
        String id = submitTurn();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        Snapshot snapshot = monitor.snapshot();
        assertThat(snapshot.active()).extracting(TaskEntry::id).containsExactly(id);
        TaskEntry view = snapshot.active().get(0);
        assertThat(view.status()).isEqualTo(TaskStatus.RUNNING);
        assertThat(view.label()).isEqualTo("Scout");
        assertThat(view.owner()).isEqualTo("alice");
        assertThat(view.detail()).contains("turn").contains("Alice asks");
        assertThat(monitor.taskCount().running()).isEqualTo(1);
        assertThat(monitor.taskCount().busy()).isTrue();
    }

    @Test
    void aFinishedTurnSaysHowManyRoundsItTook() throws Exception {
        String id = submitTurn();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        release.countDown();
        assertThat(queue.await(id, Duration.ofSeconds(5)).status()).isEqualTo(TaskStatus.COMPLETED);

        assertThat(monitor.snapshot().recent()).singleElement()
                .satisfies(view -> assertThat(view.detail()).contains("Alice asks").endsWith(" · 3 rounds"));
    }

    @Test
    void aTaskSetForLaterIsNoWorkWaiting() {
        // As an approval's time limit is: queued, and due only once the limit has passed.
        queue.submit(TaskSubmission.of("approval-time-limit", Map.of()).after(Duration.ofHours(1)));

        assertThat(monitor.taskCount().waiting()).isZero();
        assertThat(monitor.snapshot().taskCount().waiting()).isZero();
        assertThat(monitor.snapshot().active()).as("still listed on the board").hasSize(1);
    }

    @Test
    void onlyTheOwnerCancelsAndTheCancelReachesTheWorker() throws Exception {
        String id = submitTurn();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        assertThat(monitor.cancel(id, "bob")).as("answered as an unknown task").isEqualTo(CancelResult.UNKNOWN);
        assertThat(queue.get(id).orElseThrow().status()).isEqualTo(TaskStatus.RUNNING);

        assertThat(monitor.cancel(id, "alice")).isEqualTo(CancelResult.CANCELLED);
        assertThat(queue.await(id, Duration.ofSeconds(5)).status()).isEqualTo(TaskStatus.CANCELLED);

        assertThat(monitor.cancel(id, "alice")).isEqualTo(CancelResult.ALREADY_FINISHED);
        assertThat(monitor.cancel("no-such-task", "alice")).isEqualTo(CancelResult.UNKNOWN);
        assertThat(monitor.snapshot().recent()).extracting(TaskEntry::id).containsExactly(id);
        assertThat(monitor.taskCount().busy()).isFalse();
    }

    @Test
    void aTransitionBecomesOneSnapshotForEverySubscriber() throws Exception {
        var snapshots = new CopyOnWriteArrayList<Snapshot>();
        var arrived = new CountDownLatch(1);
        var subscription = monitor.subscribe(event -> {
            snapshots.add(event.value());
            arrived.countDown();
        });

        String id = submitTurn();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(arrived.await(5, TimeUnit.SECONDS))
                .as("the submit/start burst is debounced into a snapshot")
                .isTrue();

        assertThat(snapshots.get(0).active()).extracting(TaskEntry::id).containsExactly(id);
        subscription.close();
    }

    @Test
    void aTaskOfADeletedNamespaceShowsWithoutOpeningThatNamespacesStoresAgain() throws Exception {
        var scope = ScopeSupplier.strict();
        // The sessions' store follows the bound namespace and keeps which ones it was asked in.
        List<String> asked = new CopyOnWriteArrayList<>();
        ScopeSupplier following = new ScopeSupplier() {
            @Override
            public Scope get() {
                Scope current = scope.get();
                asked.add(current.namespace().value());
                return current;
            }

            @Override
            public <T> T callIn(Scope in, java.util.concurrent.Callable<T> body) throws Exception {
                return scope.callIn(in, body);
            }
        };
        var namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        Namespace acme = namespaces.create("acme", null, UserId.of("alice")).id();
        SessionManagement sessions = scope.runIn(Scope.system(acme), () -> alicesSession(ALICE_SESSION, following));
        asked.clear();
        release.countDown();                                     // the stand-in worker finishes at once
        String live = queue.submit(TaskSubmission.of(TURN, Map.of(
                "sessionId", ALICE_SESSION.value(), "agent", SCOUT, "namespace", "acme")));
        String orphan = queue.submit(TaskSubmission.of(TURN, Map.of(
                "sessionId", SessionId.random().value(), "namespace", "gone")));
        queue.await(live, Duration.ofSeconds(5));
        queue.await(orphan, Duration.ofSeconds(5));

        TaskMonitor board = new TaskMonitor(queue, runtime(sessions, registry -> {
            registry.provide(ScopeSupplier.class, () -> scope);
            registry.provide(NamespaceService.class, () -> namespaces);
        }));
        try {
            Snapshot snapshot = board.snapshot();

            assertThat(asked).as("no store is asked in a namespace that is not there").doesNotContain("gone");
            TaskEntry orphanView = snapshot.recent().stream().filter(v -> v.id().equals(orphan)).findFirst().orElseThrow();
            assertThat(orphanView.label()).isEqualTo("Agent turn");
            assertThat(orphanView.owner()).isNull();
            TaskEntry liveView = snapshot.recent().stream().filter(v -> v.id().equals(live)).findFirst().orElseThrow();
            assertThat(liveView.label()).isEqualTo("Scout");
            assertThat(liveView.owner()).isEqualTo("alice");
        } finally {
            board.shutdown();
        }
    }

    @Test
    void theBoardOfANamespaceShowsItsOwnTasksAndTheUnstampedOnes() throws Exception {
        String acme = queue.submit(TaskSubmission.of(TURN, Map.of(
                "sessionId", ALICE_SESSION.value(), "namespace", "acme")));
        String other = queue.submit(TaskSubmission.of(TURN, Map.of(
                "sessionId", SessionId.random().value(), "namespace", "other")));
        String unstamped = submitTurn();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        ai.mindconnect.agent.scope.Namespace ns = new ai.mindconnect.agent.scope.Namespace("acme");

        // A task between QUEUED and RUNNING is in neither list for an instant — the monitor reads
        // one status after the other. Every worker blocks until released, so wait until all three
        // RUN: from then on no task changes its status while the test counts.
        for (int i = 0; i < 250 && queue.byStatus(TaskStatus.RUNNING, 10).size() < 3; i++) {
            Thread.sleep(20);
        }
        assertThat(queue.byStatus(TaskStatus.RUNNING, 10)).as("all three tasks run").hasSize(3);
        Snapshot board = monitor.snapshot().in(ns);

        assertThat(board.active()).extracting(TaskEntry::id).containsExactlyInAnyOrder(acme, unstamped);
        assertThat(monitor.snapshot().active()).extracting(TaskEntry::id).contains(other);
        assertThat(monitor.taskCount(ns).running() + monitor.taskCount(ns).waiting()).isEqualTo(2);
        assertThat(monitor.taskCount().running() + monitor.taskCount().waiting()).isEqualTo(3);
        assertThat(board.active().stream().filter(v -> v.id().equals(acme)).findFirst().orElseThrow().namespace())
                .contains(ns);
    }

    @Test
    void aMemberSeesTheirOwnTasksAndOnlyWhoOverseesTheNamespaceSeesEveryones() throws Exception {
        var namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        Namespace acme = namespaces.create("acme", null, UserId.of("root")).id();
        var asking = new java.util.concurrent.atomic.AtomicReference<>(UserId.of("bob"));
        TaskMonitor board = new TaskMonitor(queue, runtime(alicesSession(ALICE_SESSION, ScopeSupplier.withHome(acme)),
                registry -> {
                    registry.provide(NamespaceService.class, () -> namespaces);
                    registry.provide(ScopeSupplier.class, () -> asking(acme, asking::get));
                    registry.add(new ai.mindconnect.namespace.access.plugin.AccessPlugin());
                }));
        try {
            String alices = queue.submit(TaskSubmission.of(TURN, Map.of("sessionId", ALICE_SESSION.value(),
                    "agent", SCOUT, "namespace", acme.value(), "user", "alice")));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            Snapshot all = board.snapshot();

            assertThat(board.seenBy(all, UserId.of("bob"), acme).active()).isEmpty();
            assertThat(board.taskCount(acme).busy()).as("bob's badge").isFalse();
            assertThat(board.seenBy(all, UserId.of("alice"), acme).active()).extracting(TaskEntry::id).containsExactly(alices);
            assertThat(board.seenBy(all, UserId.of("root"), acme).active()).extracting(TaskEntry::id).containsExactly(alices);
            asking.set(UserId.of("alice"));
            assertThat(board.taskCount(acme).running()).as("alice's badge").isEqualTo(1);
            asking.set(UserId.of("root"));
            assertThat(board.taskCount(acme).running()).as("the badge of who oversees the namespace").isEqualTo(1);
        } finally {
            board.shutdown();
        }
    }

    @Test
    void onAStrictServerTheLiveBoardDecidesAsTheRequestThatSubscribed() throws Exception {
        var namespaces = new DefaultNamespaceService(new InMemoryNamespaceRepository(), Namespace.DEFAULT);
        Namespace acme = namespaces.create("acme", null, UserId.of("root")).id();
        Namespace foreign = namespaces.create("foreign", null, UserId.of("carol")).id();
        ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
        TaskMonitor board = new TaskMonitor(queue, runtime(alicesSession(ALICE_SESSION, ScopeSupplier.withHome(acme)),
                registry -> {
                    registry.provide(NamespaceService.class, () -> namespaces);
                    registry.provide(ScopeSupplier.class, () -> scope);
                    registry.add(new ai.mindconnect.namespace.access.plugin.AccessPlugin());
                }));
        var seen = new java.util.concurrent.ConcurrentHashMap<String, Snapshot>();
        var subscriptions = new CopyOnWriteArrayList<ai.mindconnect.channel.Subscription>();
        try {
            String alices = queue.submit(TaskSubmission.of(TURN, Map.of("sessionId", ALICE_SESSION.value(),
                    "agent", SCOUT, "namespace", acme.value(), "user", "alice")));
            String foreigns = queue.submit(TaskSubmission.of(TURN, Map.of("sessionId", ALICE_SESSION.value(),
                    "agent", SCOUT, "namespace", foreign.value(), "user", "alice")));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            for (var viewer : List.of(Map.entry("bob", acme), Map.entry("alice", acme), Map.entry("root", acme),
                    Map.entry("root", foreign))) {
                UserId user = UserId.of(viewer.getKey());
                scope.runIn(Scope.of(viewer.getValue(), user), () -> subscriptions.add(board.subscribe(event ->
                        seen.put(user.value() + "@" + viewer.getValue().value(),
                                board.seenBy(event.value(), user, viewer.getValue())))));
            }
            board.onStateChanged(queue.get(alices).orElseThrow());
            long deadline = System.currentTimeMillis() + 5000;
            while (seen.size() < 4 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }

            assertThat(seen).hasSize(4);
            assertThat(seen.get("bob@acme").active()).as("a member who owns nothing").isEmpty();
            assertThat(seen.get("alice@acme").active()).extracting(TaskEntry::id).containsExactly(alices);
            assertThat(seen.get("root@acme").active()).as("who oversees acme").extracting(TaskEntry::id)
                    .containsExactly(alices);
            assertThat(seen.get("root@foreign").active()).as("a namespace root does not oversee")
                    .extracting(TaskEntry::id).doesNotContain(foreigns, alices);
        } finally {
            subscriptions.forEach(ai.mindconnect.channel.Subscription::close);
            board.shutdown();
        }
    }

    /** The scope of {@code user} in {@code namespace}, or the scope work is run in, as a server binds it. */
    static ScopeSupplier asking(Namespace namespace, Supplier<UserId> user) {
        ThreadLocal<Scope> runIn = new ThreadLocal<>();
        return new ScopeSupplier() {
            @Override
            public Scope get() {
                return runIn.get() != null ? runIn.get() : Scope.of(namespace, user.get());
            }

            @Override
            public <T> T callIn(Scope in, java.util.concurrent.Callable<T> body) throws Exception {
                Scope before = runIn.get();
                runIn.set(in);
                try {
                    return body.call();
                } finally {
                    runIn.set(before);
                }
            }
        };
    }

    /**
     * Root asks, and sees every task as an admin of a namespace with sign-in on does: the registry's guard is the
     * runtime's, which allows everything.
     */
    static final Consumer<PluginRegistry> AS_ROOT = registry -> registry.provide(ScopeSupplier.class,
            () -> () -> Scope.of(new Namespace("test"), UserId.of("root")));
}
