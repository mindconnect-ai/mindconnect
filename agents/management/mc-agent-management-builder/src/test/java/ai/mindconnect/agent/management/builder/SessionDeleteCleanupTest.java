package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;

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
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.permission.PermissionPlugin;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.schema.Schema;

/**
 * Deleting a session takes what the task queue keeps of it along: a turn that waits for an approval
 * nobody will give any more is cancelled — and forgotten after the retention like any finished turn —
 * and the session's line of turns is gone, on files its file. Another session's line stays.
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

    @Test
    void deleting_a_session_cancels_its_waiting_turn_and_forgets_its_line_and_another_sessions_line_stays()
            throws Exception {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .tool(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed"))
                .agent(OPERATOR).permissionRule(PermissionRule.ask("deploy"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, PermissionPlugin.NO_APPROVAL_TIME_LIMIT)
                .setting(InstallationSetting.TASK_QUEUE_RETENTION, Duration.ofMillis(1))
                .setting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL, Duration.ofMillis(50))
                .without(SessionTitleGeneratorPlugin.class)
                .build()) {
            TurnService turns = runtime.sessionRuntime().turnService();
            Session deleted = runtime.sessionRuntime().openSession(SessionSpec.of(ADA, OPERATOR));
            Session kept = runtime.sessionRuntime().openSession(SessionSpec.of(ADA, OPERATOR));
            model.add(TurnMessage.toolCalls(List.of(new ToolCall("c1", "deploy", Map.of()))));
            Turn waiting = runtime.sessionRuntime().start(deleted.id(), "Deploy it.");
            assertThat(waiting.waitsForAnswer()).isTrue();
            model.add(TurnMessage.assistant("Hello."));
            assertThat(runtime.sessionRuntime().ask(kept.id(), "Hi.")).isEqualTo("Hello.");
            assertThat(line(deleted.id())).exists();

            runtime.sessionManagement().delete(deleted.id());

            assertThat(turns.find(waiting.id())).hasValueSatisfying(turn ->
                    assertThat(turn.status()).isEqualTo(TurnStatus.CANCELLED));
            assertThat(line(deleted.id())).doesNotExist();
            assertThat(line(kept.id())).exists();
            long deadline = System.currentTimeMillis() + 10_000;
            while (turns.find(waiting.id()).isPresent() && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            assertThat(turns.find(waiting.id())).as("forgotten after the retention").isEmpty();
            assertThat(Files.list(data.resolve("task-queue/tasks")).map(Path::getFileName).map(Path::toString))
                    .noneMatch(file -> file.startsWith(waiting.id().value()));
        }
    }

    /** The file of the session's line of turns in the namespace {@code local}. */
    private Path line(SessionId sessionId) {
        return data.resolve("task-queue/shared-state/session-turns%3Alocal%3A" + sessionId.value() + ".json");
    }
}
