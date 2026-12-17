package ai.mindconnect.agent.management.builder;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.RegistryHook;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.agent.scope.Scope;

/**
 * Deleting a session takes what the task queue keeps of it along: a turn that waits for an approval
 * nobody will give any more is cancelled — and forgotten after the retention like any finished turn —
 * and the session's line of turns is gone, on files its file. Another session's line stays. A turn that works or
 * waits is stopped, and its end told, before the session is gone.
 */
@Timeout(60)
class SessionDeleteCleanupTest {

    /** Answers from a script, then with "Done.". */
    private static final class ScriptedGateway implements ModelGateway {
        private final Deque<TurnMessage> script = new ArrayDeque<>();

        synchronized void add(TurnMessage answer) {
            script.add(answer);
        }

        @Override
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Deploys.")
            .withInstructions("You operate.")
            .withTools(List.of("deploy", "wait", "clean"));

    @TempDir
    Path data;

    private final ScriptedGateway model = new ScriptedGateway();
    private final Semaphore working = new Semaphore(0);
    private final AtomicInteger ended = new AtomicInteger();
    /** What the tool {@code clean} does. */
    private volatile Runnable clean = () -> { };

    @Test
    void deleting_a_session_cancels_its_waiting_turn_and_forgets_its_line_and_another_sessions_line_stays()
            throws Exception {
        Session deleted;
        TurnId waiting;
        // The cancelled turn is read before any retention may forget it: the default one keeps it an hour.
        try (LocalManagementRuntime runtime = runtime(InstallationSetting.TASK_QUEUE_RETENTION.defaultValue(),
                new DefaultPluginRegistry())) {
            deleted = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR));
            Session kept = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR));
            model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of()))));
            Turn turn = SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(deleted.id(), "Deploy it."));
            waiting = turn.id();
            assertThat(turn.waitsForAnswer()).isTrue();
            model.add(TurnMessage.assistant("Hello."));
            assertThat(SessionRuntimeUnderneath.of(runtime).turnService().ask(kept.id(), "Hi.")).isEqualTo("Hello.");
            assertThat(line(deleted.id())).exists();

            runtime.in(Scope.local()).sessionManagement().delete(deleted.id());

            assertThat(SessionRuntimeUnderneath.of(runtime).turnService().findTurn(waiting).orElseThrow().status()).isEqualTo(TurnStatus.CANCELLED);
            assertThat(line(deleted.id())).doesNotExist();
            assertThat(line(kept.id())).exists();
        }
        PluginRegistry registry = new DefaultPluginRegistry();
        try (LocalManagementRuntime runtime = runtime(Duration.ofMillis(1), registry)) {
            TurnService turns = registry.get(TurnService.class);
            long deadline = System.currentTimeMillis() + 10_000;
            while (turns.findTurn(waiting).isPresent() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertThat(turns.findTurn(waiting)).as("forgotten after the retention").isEmpty();
            assertThat(Files.list(data.resolve("task-queue/tasks")).map(Path::getFileName).map(Path::toString))
                    .noneMatch(file -> file.startsWith(waiting.value()));
        }
    }

    @Test
    void deleting_a_session_whose_turn_waits_tells_its_listener_the_end_once() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (LocalManagementRuntime runtime = runtime(Duration.ofHours(1), registry)) {
            SessionId deleted = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR)).id();
            model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of()))));
            TurnId waiting = SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(deleted, "Deploy it.")).id();
            EndRecording listener = new EndRecording();
            SessionRuntimeUnderneath.of(runtime).turnService().listen(waiting, listener);

            runtime.in(Scope.local()).sessionManagement().delete(deleted);

            assertToldOnceAndNothingLeft(listener, registry, deleted);
        }
    }

    /** The turn calls a tool that works on after the stop, and a message waits for it and would start a turn at its end. */
    @Test
    void deleting_a_session_whose_turn_runs_stops_it_first_tells_its_end_once_and_nothing_is_stored_afterwards()
            throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (LocalManagementRuntime runtime = runtime(Duration.ofHours(1), registry)) {
            SessionId deleted = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR)).id();
            SessionId below = SessionRuntimeUnderneath.of(runtime).sessionService()
                    .createSession(SessionSpec.of(ADA, OPERATOR).childOf(deleted)).id();
            List<EndRecording> listeners = List.of(new EndRecording(), new EndRecording());
            for (SessionId session : List.of(deleted, below)) {
                model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c-" + session.value(), "wait", Map.of()))));
                TurnId running = SessionRuntimeUnderneath.of(runtime).turnService().submit(TurnRequest.text(session, "Wait."),
                        listeners.get(session.equals(deleted) ? 0 : 1));
                assertThat(working.tryAcquire(10, TimeUnit.SECONDS)).isTrue();
                SessionRuntimeUnderneath.of(runtime).turnService().steer(running, List.of(ContentPart.text("Still there?")));
            }

            runtime.in(Scope.local()).sessionManagement().delete(deleted);

            assertThat(ended).as("the calls had ended when the sessions were gone").hasValue(2);
            assertToldOnceAndNothingLeft(listeners.get(0), registry, deleted);
            assertToldOnceAndNothingLeft(listeners.get(1), registry, below);
        }
    }

    @Test
    void a_tool_cannot_delete_the_session_it_is_called_in_and_the_turn_goes_on() {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (LocalManagementRuntime runtime = runtime(Duration.ofHours(1), registry)) {
            SessionId session = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR)).id();
            AtomicReference<Throwable> refused = new AtomicReference<>();
            clean = () -> refused.set(catchThrowable(() -> runtime.in(Scope.local()).sessionManagement().delete(session)));
            model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "clean", Map.of()))));

            Turn turn = SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(session, "Clean up."));

            assertThat(refused.get()).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("cannot be deleted by a turn that runs in it");
            assertThat(turn.status()).isEqualTo(TurnStatus.COMPLETED);
            assertThat(registry.get(SessionRepository.class).findById(session)).isPresent();
        }
    }

    /** The queue has stored the turn's end and is slow to tell it: a deletion at that moment waits for the telling. */
    @Test
    void deleting_a_session_whose_turn_ends_by_itself_just_then_still_tells_its_end() throws Exception {
        PluginRegistry registry = new DefaultPluginRegistry();
        Semaphore stored = new Semaphore(0);
        Plugin slowTelling = new Plugin() {
            @Override
            public String name() {
                return "slow-telling";
            }

            @Override
            public void install(PluginRegistry into) {
                // As the runtime prepares: before the turn service listens, so heard before it.
                into.before(RegistryHook.START, start -> {
                    into.get(TaskQueue.class).addListener(new TaskListener() {
                        @Override
                        public void onTerminal(TaskRecord task) {
                            stored.release();
                            LockSupport.parkNanos(Duration.ofMillis(500).toNanos());
                        }
                    });
                    return BeforeOutcome.proceed(start);
                });
            }
        };
        try (LocalManagementRuntime runtime = builder(Duration.ofHours(1), registry).plugin(slowTelling).build()) {
            SessionId deleted = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR)).id();
            EndRecording listener = new EndRecording();
            SessionRuntimeUnderneath.of(runtime).turnService().submit(TurnRequest.text(deleted, "Hi."), listener);
            assertThat(stored.tryAcquire(10, TimeUnit.SECONDS)).isTrue();

            runtime.in(Scope.local()).sessionManagement().delete(deleted);

            assertThat(listener.told.tryAcquire(5, TimeUnit.SECONDS)).as("the end is told").isTrue();
            assertThat(listener.ends).containsExactly(TurnStatus.COMPLETED);
            assertThat(registry.get(SessionRepository.class).findById(deleted)).isEmpty();
        }
    }

    private static void assertToldOnceAndNothingLeft(EndRecording listener, PluginRegistry registry, SessionId session)
            throws InterruptedException {
        assertThat(listener.told.tryAcquire(10, TimeUnit.SECONDS)).as("the end is told").isTrue();
        Thread.sleep(300);      // what still worked would tell or write by then
        assertThat(listener.ends).containsExactly(TurnStatus.CANCELLED);
        assertThat(registry.get(SessionRepository.class).findById(session)).isEmpty();
        assertThat(registry.get(SessionMessageRepository.class).findBySession(session)).isEmpty();
        assertThat(registry.get(TurnService.class).findUnfinishedTurn(session)).isEmpty();
    }

    /** The ends a listener was told. */
    private static final class EndRecording implements TurnListener {
        private final List<TurnStatus> ends = new CopyOnWriteArrayList<>();
        private final Semaphore told = new Semaphore(0);

        @Override
        public void onEvent(TurnEvent event) {
        }

        @Override
        public void onEnded(Turn turn) {
            ends.add(turn.status());
            told.release();
        }
    }

    /** A tool that needs a moment to end after it was stopped. */
    private String waitForTheStop() {
        working.release();
        try {
            Thread.sleep(60_000);
        } catch (InterruptedException stopped) {
            long until = System.nanoTime() + Duration.ofMillis(200).toNanos();
            while (System.nanoTime() < until) {
                Thread.onSpinWait();
            }
        }
        ended.incrementAndGet();
        return "waited";
    }

    /**
     * A runtime on the test's data directory, installed in {@code registry}, whose task queue forgets
     * finished turns after {@code retention}.
     */
    private LocalManagementRuntime runtime(Duration retention, PluginRegistry registry) {
        return builder(retention, registry).build();
    }

    private ManagementRuntimeBuilder builder(Duration retention, PluginRegistry registry) {
        return new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(data)
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
                .tool(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed"))
                .tool(Tool.of("wait", "Waits.", Schema.object(), arguments -> waitForTheStop()))
                .tool(Tool.of("clean", "Cleans up.", Schema.object(), arguments -> {
                    clean.run();
                    return "cleaned";
                }))
                .agent(OPERATOR).permissionRule(PermissionRule.ask("deploy"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, PermissionPlugin.NO_APPROVAL_TIME_LIMIT)
                .setting(InstallationSetting.TASK_QUEUE_RETENTION, retention)
                .setting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL, Duration.ofMillis(50))
                .without(SessionTitleGeneratorPlugin.class);
    }

    /** The file of the session's line of turns in the namespace {@code local}. */
    private Path line(SessionId sessionId) {
        return data.resolve("task-queue/shared-state/session-turns%3Alocal%3A" + sessionId.value() + ".json");
    }
}
