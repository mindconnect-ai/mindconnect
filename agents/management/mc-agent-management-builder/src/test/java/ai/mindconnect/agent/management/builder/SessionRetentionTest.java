package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.retention.SessionRetentionPlugin;
import ai.mindconnect.agent.management.retention.SessionRetentionSweep;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.taskqueue.TaskQueue;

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
        public synchronized LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()), Usage.of(1, 1));
        }

        @Override
        public void cancel(String requestId) {
        }
    }

    private static final UserId ADA = UserId.of("ada");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "Deploys.", "You operate.")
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
        try (ManagementRuntime runtime = installation().store().plugin(Plugin.of("skills-in-memory", into -> into.provide(
                SkillRepository.class, () -> new InMemorySkillRepository(into.get(ScopeSupplier.class))))).build()) {
            Session idle = open(runtime);
            model.add(TurnMessage.assistant("Hello."));
            runtime.sessionRuntime().ask(idle.id(), "Hi.");
            Session child = runtime.sessionRuntime().forkAsChild(idle.id());
            Session waiting = open(runtime);
            model.add(TurnMessage.toolCalls(List.of(new ToolCall("c1", "deploy", Map.of()))));
            assertThat(runtime.sessionRuntime().start(waiting.id(), "Deploy it.").waitsForAnswer()).isTrue();

            assertThat(SessionRetentionPlugin.retention(registry)).isEqualTo(Duration.ofHours(24));
            assertThat(sweep().sweep(Instant.now().plus(Duration.ofHours(23)))).isZero();
            assertThat(sweep().sweep(Instant.now().plus(Duration.ofHours(25)))).isEqualTo(1);

            assertThat(runtime.sessionManagement().find(idle.id())).isEmpty();
            assertThat(runtime.sessionManagement().find(child.id())).isEmpty();
            assertThat(runtime.sessionRuntime().sessionService().find(idle.id())).isEmpty();
            assertThat(runtime.sessionManagement().find(waiting.id())).isPresent();
            // The sweep of this hour was queued at the start, in the installation's namespace.
            long hour = Instant.now().getEpochSecond() / 3600;
            assertThat(registry.get(TaskQueue.class).get("session-retention/local/" + hour)).isPresent();
        }
    }

    @Test
    void on_files_nothing_is_deleted_unless_a_retention_is_set() {
        try (ManagementRuntime runtime = installation().build()) {
            Session session = open(runtime);
            model.add(TurnMessage.assistant("Hello."));
            runtime.sessionRuntime().ask(session.id(), "Hi.");

            assertThat(SessionRetentionPlugin.retention(registry)).isZero();
            assertThat(sweep().sweep(Instant.now().plus(Duration.ofDays(3650)))).isZero();
            assertThat(runtime.sessionManagement().find(session.id())).isPresent();
        }
    }

    @Test
    void on_files_a_retention_deletes_idle_trees_with_their_messages_and_a_childs_activity_keeps_its_root()
            throws InterruptedException {
        try (ManagementRuntime runtime = installation()
                .setting(SessionRetentionPlugin.RETENTION, Duration.ofHours(1)).build()) {
            Session idle = open(runtime);
            model.add(TurnMessage.assistant("Hello."));
            runtime.sessionRuntime().ask(idle.id(), "Hi.");
            Session root = open(runtime);
            Session child = runtime.sessionRuntime().forkAsChild(root.id());
            Thread.sleep(50);
            model.add(TurnMessage.assistant("Still here."));
            runtime.sessionRuntime().ask(child.id(), "Are you there?");
            Instant rootActive = root.createdAt();
            Instant childActive = runtime.sessionManagement().messages(child.id()).stream()
                    .map(ManagedMessage::sentAt).max(Instant::compareTo).orElseThrow();
            assertThat(childActive).isAfter(rootActive.plusMillis(40));

            // An hour after the root's own last activity, but not after its child's.
            int deleted = sweep().sweep(rootActive.plus(Duration.ofHours(1)).plusMillis(20));

            assertThat(runtime.sessionManagement().find(root.id())).isPresent();
            assertThat(runtime.sessionManagement().find(child.id())).isPresent();
            assertThat(deleted).isEqualTo(1);
            assertThat(runtime.sessionManagement().find(idle.id())).isEmpty();
            assertThat(runtime.sessionRuntime().sessionService().find(idle.id())).isEmpty();

            assertThat(sweep().sweep(childActive.plus(Duration.ofHours(1)).plusMillis(1))).isEqualTo(1);
            assertThat(runtime.sessionManagement().find(root.id())).isEmpty();
            assertThat(runtime.sessionManagement().find(child.id())).isEmpty();
        }
    }

    private SessionRetentionSweep sweep() {
        return registry.get(SessionRetentionSweep.class);
    }

    private static Session open(ManagementRuntime runtime) {
        return runtime.sessionRuntime().openSession(SessionSpec.of(ADA, OPERATOR));
    }
}
