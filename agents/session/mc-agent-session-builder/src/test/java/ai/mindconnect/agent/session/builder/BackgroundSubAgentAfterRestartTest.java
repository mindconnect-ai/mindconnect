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
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.adapter.file.FileSessionRepositoryPlugin;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.InstallationSetting;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.taskqueue.adapter.file.FileTaskQueuePlugin;

/**
 * A sub-agent started in the background whose runtime closes while it waits for an approval: the
 * next runtime over the same files, once the approval comes, tells its end on the lead's stream —
 * the start was told before the restart and is not told again.
 */
@Timeout(60)
class BackgroundSubAgentAfterRestartTest {

    private static final AgentDefinition OPERATOR = new AgentDefinition("operator", "Runs commands.", "You operate.",
            ModelSettings.ofModel("any"), List.of(ToolBinding.of("bash")), 5, Map.of());
    private static final AgentDefinition LEAD = new AgentDefinition("lead", "Delegates.", "You lead.",
            ModelSettings.ofModel("any"), List.of(), 5, Map.of()).withSubAgents(List.of("operator"));

    @TempDir
    Path directory;

    private final ScriptedModel operator = new ScriptedModel();
    private final ScriptedModel model = new ScriptedModel().forAgent("You operate.", operator);

    private SessionRuntime runtime() {
        return new SessionRuntimeBuilder().modelGateway(model).agent(OPERATOR)
                .tool(Tool.of(new ToolDefinition("bash", "Runs bash.", Map.of("type", "object")), call -> "ran bash"))
                .permissionRule(PermissionRule.ask("bash"))
                .plugin(new FileSessionRepositoryPlugin())
                .plugin(new FileTaskQueuePlugin())
                .setting(InstallationSetting.DATA_DIRECTORY, directory)
                .without(SessionTitleGeneratorPlugin.class)
                .build();
    }

    @Test
    void the_end_of_a_background_sub_agent_is_told_after_a_restart() throws Exception {
        Session lead;
        TurnId background;
        try (SessionRuntime before = runtime()) {
            List<SessionEvent> heard = new CopyOnWriteArrayList<>();
            lead = before.openSession(LEAD);
            before.subscribeIncludingChildSessions(lead.id(), heard::add);
            model.callTool("run_agent", Map.of("name", "operator", "message", "Run it.", "background", true))
                    .answer("Started it.");
            operator.callTool("bash", Map.of());
            assertThat(before.start(lead.id(), "Have it run.").status()).isEqualTo(TurnStatus.COMPLETED);

            await(() -> subAgentEvents(heard).size() == 1);
            SessionEvent started = subAgentEvents(heard).getFirst();
            assertThat(started.is(EventType.SUB_AGENT_STARTED)).isTrue();
            background = started.turnId().orElseThrow();
            TurnId waiting = background;
            await(() -> before.turnService().find(waiting).map(Turn::waitsForAnswer).orElse(false));
        }

        try (SessionRuntime after = runtime()) {
            List<SessionEvent> heard = new CopyOnWriteArrayList<>();
            after.subscribeIncludingChildSessions(lead.id(), heard::add);
            Turn waiting = after.turnService().find(background).orElseThrow();
            operator.answer("Ran it.");
            model.answer("Noted.");

            Turn ended = after.resume(background, InterruptionAnswer.approve(waiting.interruptions().getFirst().id()));

            assertThat(ended.status()).isEqualTo(TurnStatus.COMPLETED);
            await(() -> !subAgentEvents(heard).isEmpty());
            assertThat(subAgentEvents(heard)).singleElement().satisfies(done -> {
                assertThat(done.is(EventType.SUB_AGENT_DONE)).isTrue();
                assertThat(done.details()).containsEntry("agentName", "operator").containsEntry("finalText", "Ran it.");
                assertThat(done.turnId()).contains(background);
            });
            // The report of the end runs as a turn of the lead's; it is let finish before the files go.
            await(() -> model.requests().size() == 3 && after.unfinishedTurn(lead.id()).isEmpty());
        }
    }

    private static List<SessionEvent> subAgentEvents(List<SessionEvent> heard) {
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
