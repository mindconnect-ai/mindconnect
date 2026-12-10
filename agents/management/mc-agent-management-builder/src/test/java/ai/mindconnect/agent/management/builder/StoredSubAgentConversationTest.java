package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnStatus;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.scope.Scope;

/**
 * Stored agents, as the admin UI runs them: a stored sub-agent whose memory keeps nothing of
 * earlier turns — as the seeded web-researcher's — still sees its own session when its lead steers
 * it, follows it up or continues it after its round cap.
 */
@Timeout(60)
class StoredSubAgentConversationTest {

    private static final String RESEARCHES = "Researcher instructions.";

    @TempDir
    Path data;

    private final ScriptedModel researcher = new ScriptedModel();
    private final ScriptedModel model = new ScriptedModel().forAgent(RESEARCHES, researcher);
    private final PluginRegistry registry = new DefaultPluginRegistry();

    private TurnService turns() {
        return registry.get(TurnService.class);
    }

    @Test
    void a_message_steered_into_the_running_turn_comes_after_the_brief_and_the_search() throws InterruptedException {
        try (ManagementRuntime runtime = runtime(5)) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(runtime);
            ManagedSession lead = leadSession(runtime);
            List<Turn> waits = new CopyOnWriteArrayList<>();
            sessions.sessionService().listen(lead.id(), new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                }

                @Override
                public void session(SessionLifecycleEvent event) {
                }

                @Override
                public void waiting(Turn turn) {
                    waits.add(turn);
                }
            });
            model.callTool("run_agent", Map.of("name", "researcher", "message", "Research the weather.",
                            "background", true))
                    .callTool("send_to_agent", Map.of("session", "researcher-1", "message", "Hurry up."))
                    .answer("Started it.");
            researcher.callTool("web_search", Map.of());
            assertThat(sessions.turnService().run(TurnRequest.text(lead.id(), "Find out the weather.")).status()).isEqualTo(TurnStatus.COMPLETED);

            // The background sub-agent's turn, once it waits for the approval of its search.
            await(() -> !waits.isEmpty());
            Turn waiting = waits.getFirst();
            researcher.answer("Sunny.");
            model.answer("Noted.");
            sessions.turnService().resume(waiting.id(), List.of(InterruptionAnswer.approve(waiting.interruptions().getFirst().id())));

            assertThat(researcher.requests().get(1).messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Research the weather.", "search result", "Hurry up.");
            // The report of the end runs as a turn of the lead's; it is let finish before the files go.
            await(() -> model.requests().size() == 4 && turns().findUnfinishedTurn(lead.id()).isEmpty());
        }
    }

    @Test
    void a_follow_up_after_the_turn_ended_sees_the_earlier_turn() {
        try (ManagementRuntime runtime = runtime(5)) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(runtime);
            ManagedSession lead = leadSession(runtime);
            model.callTool("run_agent", Map.of("name", "researcher", "message", "Research the weather."))
                    .answer("Done.");
            researcher.callTool("web_page", Map.of()).answer("Sunny.");
            sessions.turnService().run(TurnRequest.text(lead.id(), "Find out the weather."));

            model.callTool("send_to_agent", Map.of("session", "researcher-1", "message", "And tomorrow?"))
                    .answer("Done again.");
            researcher.answer("Rain.");
            assertThat(sessions.turnService().run(TurnRequest.text(lead.id(), "And tomorrow?")).status()).isEqualTo(TurnStatus.COMPLETED);

            assertThat(researcher.requests().getLast().messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Research the weather.", "page text", "Sunny.", "And tomorrow?");
        }
    }

    @Test
    void a_sub_agent_continued_after_its_round_cap_sees_the_turn_the_cap_ended() {
        try (ManagementRuntime runtime = runtime(1)) {
            SessionRuntime sessions = SessionRuntimeUnderneath.of(runtime);
            ManagedSession lead = leadSession(runtime);
            model.callTool("run_agent", Map.of("name", "researcher", "message", "Research the weather."))
                    .answer("It stopped.");
            researcher.callTool("web_page", Map.of()).callTool("web_page", Map.of());
            sessions.turnService().run(TurnRequest.text(lead.id(), "Find out the weather."));

            model.callTool("send_to_agent", Map.of("session", "researcher-1",
                            "message", "Please finish the original research brief."))
                    .answer("Finished.");
            researcher.answer("Sunny, from the page.");
            assertThat(sessions.turnService().run(TurnRequest.text(lead.id(), "Have it finish.")).status()).isEqualTo(TurnStatus.COMPLETED);

            assertThat(researcher.requests().getLast().messages()).extracting(TurnMessage::text)
                    .containsSubsequence("Research the weather.", "page text",
                            "Please finish the original research brief.");
        }
    }

    private ManagementRuntime runtime(int maxRounds) {
        ManagementRuntime runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model).dataDirectory(data)
                .tool(Tool.of(new ToolDefinition("web_search", "Searches.", Map.of("type", "object")),
                        call -> "search result"))
                .tool(Tool.of(new ToolDefinition("web_page", "Reads a page.", Map.of("type", "object")),
                        call -> "page text"))
                .permissionRule(PermissionRule.ask("web_search"))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(AgentDefinition.of("researcher", "any")
                .withDescription("Researches.")
                .withInstructions(RESEARCHES)
                .withToolBindings(List.of(ToolBinding.of("web_search"), ToolBinding.of("web_page")))
                .withMaxRounds(maxRounds)
                .withMetadata("memory", Map.of("strategy", "none"))));
        return runtime;
    }

    private static ManagedSession leadSession(ManagementRuntime runtime) {
        ManagedAgent lead = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                AgentDefinition.of("lead", "any")
                        .withDescription("Leads.")
                        .withInstructions("Lead instructions.")
                        .withSubAgents(List.of("researcher"))));
        return runtime.in(Scope.local()).sessionManagement().createSession(runtime.in(Scope.local()).sessionManagement().specOn(UserId.of("ada"), lead.id()));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }
}
