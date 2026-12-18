package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * A sub-agent started in the background whose runtime closes while it waits for an approval: the
 * next runtime over the same files, once the approval comes, tells its end on the lead's stream —
 * the start was told before the restart and is not told again.
 */
@Timeout(60)
class BackgroundSubAgentAfterRestartTest {

    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions("You operate.")
            .withToolBindings(List.of(ToolBinding.of("bash")))
            .withMaxRounds(5);
    private static final AgentDefinition LEAD = AgentDefinition.of("lead", "any")
            .withDescription("Delegates.")
            .withInstructions("You lead.")
            .withMaxRounds(5)
            .withSubAgents(List.of("operator"));

    @TempDir
    Path directory;

    private final ScriptedModel operator = new ScriptedModel();
    private final ScriptedModel model = new ScriptedModel().forAgent("You operate.", operator);

    /** The services of the runtime built last; one registry per runtime. */
    private PluginRegistry registry;

    private TurnService turnService() {
        return registry.get(TurnService.class);
    }

    private SessionRuntime runtime() {
        registry = new DefaultPluginRegistry();
        return new SessionRuntimeBuilder().registry(registry).modelGateway(model).agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileTaskQueuePlugin())
                .setting(InstallationSetting.TASK_QUEUE_PERSISTENCE, InstallationSetting.FILE)
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
    }

    @Test
    void the_end_of_a_background_sub_agent_is_told_after_a_restart() throws Exception {
        Session lead;
        TurnId background;
        try (SessionRuntime before = runtime()) {
            List<TurnEvent> heard = new CopyOnWriteArrayList<>();
            lead = before.sessionService().createSession(SessionSpec.of(LEAD));
            before.sessionService().listen(lead.id(), SessionRecording.ofEvents(heard::add));
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                    .answer("Started it.");
            operator.callTool("bash", Map.of());
            assertThat(before.turnService().run(TurnRequest.text(lead.id(), "Have it run.")).status()).isEqualTo(TurnStatus.COMPLETED);

            await(() -> subAgentEvents(heard).size() == 1);
            TurnEvent started = subAgentEvents(heard).getFirst();
            assertThat(started.is(EventType.SUB_AGENT_STARTED)).isTrue();
            background = started.turnId().orElseThrow();
            TurnId waiting = background;
            await(() -> turnService().findTurn(waiting).map(Turn::waitsForAnswer).orElse(false));
        }

        try (SessionRuntime after = runtime()) {
            List<TurnEvent> heard = new CopyOnWriteArrayList<>();
            after.sessionService().listen(lead.id(), SessionRecording.ofEvents(heard::add));
            Turn waiting = turnService().findTurn(background).orElseThrow();
            operator.answer("Ran it.");
            model.answer("Noted.");

            Turn ended = after.turnService().resume(background, List.of(InterruptionAnswer.approve(waiting.interruptions().getFirst().id())));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            await(() -> !subAgentEvents(heard).isEmpty());
            assertThat(subAgentEvents(heard)).singleElement().satisfies(done -> {
                assertThat(done.is(EventType.SUB_AGENT_DONE)).isTrue();
                assertThat(done.details()).containsEntry("agentName", "operator").containsEntry("text", "Ran it.");
                assertThat(done.turnId()).contains(background);
            });
            // The report of the end runs as a turn of the lead's; it is let finish before the files go.
            await(() -> model.requests().size() == 3 && turnService().findUnfinishedTurn(lead.id()).isEmpty());
        }
    }

    private static List<TurnEvent> subAgentEvents(List<TurnEvent> heard) {
        return heard.stream()
                .filter(event -> event.is(EventType.SUB_AGENT_STARTED) || event.is(EventType.SUB_AGENT_DONE))
                .toList();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
