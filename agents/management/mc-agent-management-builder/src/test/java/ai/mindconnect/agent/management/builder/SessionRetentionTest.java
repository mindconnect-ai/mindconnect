package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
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
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.retention.SessionRetentionPlugin;
import ai.mindconnect.agent.management.retention.SessionRetentionSweep;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.taskqueue.TaskQueue;
import ai.mindconnect.taskqueue.TaskRecord;
import ai.mindconnect.taskqueue.TaskStatus;

/**
 * Session trees nobody has used for longer than the retention are deleted with everything kept of
 * them; a tree that still waits for an answer, or whose sub-session was used lately, stays. Sessions
 * in memory are kept a day unless set otherwise, sessions on files for good unless a retention is set.
 * The sweep is asked with the time it runs at, so a day passes without waiting for it.
 */
@Timeout(60)
class SessionRetentionTest {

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
            .withTools(List.of("deploy"));

    @TempDir
    Path data;

    private final ScriptedGateway model = new ScriptedGateway();
    private final PluginRegistry registry = new DefaultPluginRegistry();

    private ManagementRuntimeBuilder installation() {
        return new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(data)
                .tool(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed"))
                .agent(OPERATOR).permissionRule(PermissionRule.ask("deploy"))
                .without(SessionTitleGeneratorPlugin.class);
    }

    @Test
    void in_memory_an_idle_tree_is_deleted_after_a_day_and_one_that_waits_for_an_answer_stays() {
        // Everything in memory; the stored skills too, which no plugin brings there.
        try (LocalManagementRuntime runtime = installation().setting(PersistenceSetting.of(Persistence.MEMORY)).plugin(Plugin.of("skills-in-memory", into -> into.provide(
                SkillRepository.class, () -> new InMemorySkillRepository(into.get(ScopeSupplier.class))))).build()) {
            Session idle = open(runtime);
            model.add(TurnMessage.assistant("Hello."));
            SessionRuntimeUnderneath.of(runtime).turnService().ask(idle.id(), "Hi.");
            Session child = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.forkOf(idle).childOf(idle.id()));
            Session waiting = open(runtime);
            model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of()))));
            assertThat(SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(waiting.id(), "Deploy it.")).waitsForAnswer()).isTrue();

            assertThat(SessionRetentionPlugin.retention(registry)).isEqualTo(Duration.ofHours(24));
            assertThat(sweep().sweep(Instant.now().plus(Duration.ofHours(23)))).isZero();
            assertThat(sweep().sweep(Instant.now().plus(Duration.ofHours(25)))).isEqualTo(1);

            assertThatThrownBy(() -> runtime.in(Scope.local()).sessionManagement().getSession(idle.id())).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> runtime.in(Scope.local()).sessionManagement().getSession(child.id())).isInstanceOf(IllegalArgumentException.class);
            assertThat(registry.get(SessionService.class).findSession(idle.id())).isEmpty();
            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(waiting.id())).isNotNull();
            // The sweep of this hour was queued at the start, in the installation's namespace.
            long hour = Instant.now().getEpochSecond() / 3600;
            assertThat(registry.get(TaskQueue.class).get("session-retention/local/" + hour)).isPresent();
        }
    }

    @Test
    void on_files_nothing_is_deleted_unless_a_retention_is_set() {
        try (LocalManagementRuntime runtime = installation().build()) {
            Session session = open(runtime);
            model.add(TurnMessage.assistant("Hello."));
            SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Hi.");

            assertThat(SessionRetentionPlugin.retention(registry)).isZero();
            assertThat(sweep().sweep(Instant.now().plus(Duration.ofDays(3650)))).isZero();
            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(session.id())).isNotNull();
        }
    }

    @Test
    void on_files_a_retention_deletes_idle_trees_with_their_messages_and_a_childs_activity_keeps_its_root()
            throws InterruptedException {
        try (LocalManagementRuntime runtime = installation()
                .setting(SessionRetentionPlugin.RETENTION, Duration.ofHours(1)).build()) {
            Session idle = open(runtime);
            model.add(TurnMessage.assistant("Hello."));
            SessionRuntimeUnderneath.of(runtime).turnService().ask(idle.id(), "Hi.");
            Session root = open(runtime);
            Session child = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.forkOf(root).childOf(root.id()));
            Thread.sleep(50);
            model.add(TurnMessage.assistant("Still here."));
            SessionRuntimeUnderneath.of(runtime).turnService().ask(child.id(), "Are you there?");
            Instant rootActive = root.createdAt();
            Instant childActive = runtime.in(Scope.local()).sessionManagement().getMessages(child.id()).stream()
                    .map(ManagedMessage::sentAt).max(Instant::compareTo).orElseThrow();
            assertThat(childActive).isAfter(rootActive.plusMillis(40));

            // An hour after the root's own last activity, but not after its child's.
            int deleted = sweep().sweep(rootActive.plus(Duration.ofHours(1)).plusMillis(20));

            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(root.id())).isNotNull();
            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(child.id())).isNotNull();
            assertThat(deleted).isEqualTo(1);
            assertThatThrownBy(() -> runtime.in(Scope.local()).sessionManagement().getSession(idle.id())).isInstanceOf(IllegalArgumentException.class);
            assertThat(registry.get(SessionService.class).findSession(idle.id())).isEmpty();

            assertThat(sweep().sweep(childActive.plus(Duration.ofHours(1)).plusMillis(1))).isEqualTo(1);
            assertThatThrownBy(() -> runtime.in(Scope.local()).sessionManagement().getSession(root.id())).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> runtime.in(Scope.local()).sessionManagement().getSession(child.id())).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void the_sweep_runs_as_the_system_though_it_is_called_in_a_users_scope() {
        try (LocalManagementRuntime runtime = installation()
                .setting(SessionRetentionPlugin.RETENTION, Duration.ofHours(1)).build()) {
            Session adas = open(runtime);
            ScopeSupplier scope = registry.get(ScopeSupplier.class);

            // bob may not even read ada's session: as bob, the sweep would find nothing to delete.
            int deleted = runtime.scopeSupplier().runIn(Scope.of(Scope.local().namespace(), UserId.of("bob")),
                    () -> sweep().sweep(Instant.now().plus(Duration.ofHours(2))));

            assertThat(deleted).isEqualTo(1);
            assertThat(registry.get(SessionService.class).findSession(adas.id())).isEmpty();
            assertThat(scope.get().userIfAny()).as("the scope is the caller's again").isEmpty();
        }
    }

    @Test
    void a_sweep_that_fails_still_queues_the_sweep_of_the_next_hour() throws InterruptedException {
        try (LocalManagementRuntime runtime = installation().build()) {
            open(runtime);
        }
        // A new runtime over the same files, with a retention that makes the session idle and a cleanup
        // that fails its delete: the sweep at the start throws.
        PluginRegistry again = new DefaultPluginRegistry();
        Plugin failingCleanup = Plugin.of("failing-cleanup", into -> into.contribute(SessionCleanup.class, session -> {
            throw new IllegalStateException("The cleanup failed");
        }));
        long hour = Instant.now().getEpochSecond() / 3600;
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().registry(again).modelGateway(model)
                .dataDirectory(data).without(SessionTitleGeneratorPlugin.class)
                .setting(SessionRetentionPlugin.RETENTION, Duration.ofMillis(1)).plugin(failingCleanup).build()) {
            TaskQueue queue = again.get(TaskQueue.class);
            String thisHour = "session-retention/local/" + hour;
            Instant deadline = Instant.now().plusSeconds(20);
            while (queue.get(thisHour).map(TaskRecord::status).filter(TaskStatus::terminal).isEmpty()
                    && Instant.now().isBefore(deadline)) {
                Thread.sleep(20);
            }
            assertThat(queue.get(thisHour)).map(TaskRecord::status).contains(TaskStatus.FAILED);
            assertThat(queue.get("session-retention/local/" + (hour + 1))).isPresent();
        }
    }

    @Test
    void a_runtime_that_works_later_queues_no_sweep_before_its_work_begins() {
        try (LocalManagementRuntime runtime = installation().setting(SessionRetentionPlugin.RETENTION, Duration.ofHours(1))
                .workLater().build()) {
            TaskQueue queue = registry.get(TaskQueue.class);
            assertThat(queue.byStatus(TaskStatus.QUEUED, 10)).isEmpty();
            assertThat(queue.hasRegisteredType("session-retention")).isFalse();

            registry.startWork();

            assertThat(queue.hasRegisteredType("session-retention")).isTrue();
            assertThat(queue.await("session-retention/local/" + Instant.now().getEpochSecond() / 3600, Duration.ofSeconds(10))
                    .status()).isEqualTo(TaskStatus.COMPLETED);
        }
    }

    @Test
    void an_installation_without_the_retention_plugin_builds_and_queues_no_sweep() {
        try (LocalManagementRuntime runtime = installation().setting(PersistenceSetting.of(Persistence.MEMORY)).plugin(Plugin.of("skills-in-memory", into -> into.provide(
                SkillRepository.class, () -> new InMemorySkillRepository(into.get(ScopeSupplier.class)))))
                .without(SessionRetentionPlugin.class).build()) {
            long hour = Instant.now().getEpochSecond() / 3600;
            assertThat(registry.get(TaskQueue.class).get("session-retention/local/" + hour)).isEmpty();
            assertThat(registry.find(SessionRetentionSweep.class)).isEmpty();
        }
    }

    private SessionRetentionSweep sweep() {
        return registry.get(SessionRetentionSweep.class);
    }

    private static Session open(LocalManagementRuntime runtime) {
        return SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ADA, OPERATOR));
    }
}
