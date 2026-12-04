package ai.mindconnect.agent.management.builder;

import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
        public synchronized LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                          BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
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
        Session deleted;
        TurnId waiting;
        // The cancelled turn is read before any retention may forget it: the default one keeps it an hour.
        try (ManagementRuntime runtime = runtime(InstallationSetting.TASK_QUEUE_RETENTION.defaultValue(),
                new DefaultPluginRegistry())) {
            deleted = runtime.sessionRuntime().sessionService().open(SessionSpec.of(ADA, OPERATOR));
            Session kept = runtime.sessionRuntime().sessionService().open(SessionSpec.of(ADA, OPERATOR));
            model.add(TurnMessage.toolCalls(List.of(ToolCall.of("c1", "deploy", Map.of()))));
            Turn turn = runtime.turnService().run(TurnRequest.text(deleted.id(), "Deploy it."));
            waiting = turn.id();
            assertThat(turn.waitsForAnswer()).isTrue();
            model.add(TurnMessage.assistant("Hello."));
            assertThat(runtime.turnService().ask(kept.id(), "Hi.")).isEqualTo("Hello.");
            assertThat(line(deleted.id())).exists();

            runtime.sessionManagement().delete(deleted.id());

            assertThat(runtime.turnService().findTurn(waiting).orElseThrow().status()).isEqualTo(TurnStatus.CANCELLED);
            assertThat(line(deleted.id())).doesNotExist();
            assertThat(line(kept.id())).exists();
        }
        PluginRegistry registry = new DefaultPluginRegistry();
        try (ManagementRuntime runtime = runtime(Duration.ofMillis(1), registry)) {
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

    /**
     * A runtime on the test's data directory, installed in {@code registry}, whose task queue forgets
     * finished turns after {@code retention}.
     */
    private ManagementRuntime runtime(Duration retention, PluginRegistry registry) {
        return new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(data)
                .tool(Tool.of("deploy", "Deploys.", Schema.object(), arguments -> "deployed"))
                .agent(OPERATOR).permissionRule(PermissionRule.ask("deploy"))
                .setting(PermissionPlugin.APPROVAL_TIME_LIMIT, PermissionPlugin.NO_APPROVAL_TIME_LIMIT)
                .setting(InstallationSetting.TASK_QUEUE_RETENTION, retention)
                .setting(InstallationSetting.TASK_QUEUE_MAINTENANCE_INTERVAL, Duration.ofMillis(50))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
    }

    /** The file of the session's line of turns in the namespace {@code local}. */
    private Path line(SessionId sessionId) {
        return data.resolve("task-queue/shared-state/session-turns%3Alocal%3A" + sessionId.value() + ".json");
    }
}
