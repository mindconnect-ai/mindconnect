package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAgent;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.tool.domain.ToolSettings;
import ai.mindconnect.agent.tool.port.out.ToolFactory;
import ai.mindconnect.agent.tool.port.out.ToolRepository;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.scope.Scope;

/**
 * A session opened on a stored agent runs every turn on the agent's definition as it was when the session
 * began — whether the turn is submitted to the turn service or started through the session runtime —
 * while what the installation decides by name stays live. A session stored when sessions still followed
 * their agent takes the agent as it is at its next turn, from then on as any other.
 */
@Timeout(30)
class StoredAgentKeptTest {

    private static final UserId ADA = UserId.of("ada");

    @TempDir
    Path data;

    private final RecordingModel model = new RecordingModel();

    @Test
    void a_turn_submitted_to_the_turn_service_runs_on_the_definition_the_session_began_with() throws InterruptedException {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model)
                .dataDirectory(data).build()) {
            ManagedAgent stored = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                    AgentDefinition.of("helper", "any")
                            .withDescription("Helps.")
                            .withInstructions("First instructions.")));
            ManagedSession session = runtime.in(Scope.local()).sessionManagement().createSession(runtime.in(Scope.local()).sessionManagement().specOn(ADA, stored.id()));
            TurnService turns = registry.get(TurnService.class);

            awaitEnd(turns, turns.submit(TurnRequest.text(session.id(), "One."), TurnListener.NOBODY));
            assertThat(outdated(runtime, session.id())).isEmpty();
            edit(runtime, stored, "Second instructions.");
            awaitEnd(turns, turns.submit(TurnRequest.text(session.id(), "Two."), TurnListener.NOBODY));

            assertThat(model.instructions()).hasSize(2).allSatisfy(seen ->
                    assertThat(seen).contains("First instructions.").doesNotContain("Second instructions."));
            assertThat(outdated(runtime, session.id())).contains(SessionAgent.Outdated.AGENT_CHANGED);
            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(session.id()).agent().orElseThrow()
                    .changedInSession()).as("kept on files, the copy still reads as what the session began with")
                    .isFalse();
        }
    }

    @Test
    void a_turn_run_through_the_session_runtime_runs_on_the_definition_the_session_began_with() {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            ManagedAgent stored = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                    AgentDefinition.of("helper", "model-one")
                            .withDescription("Helps.")
                            .withInstructions("First instructions.")));
            ManagedSession opened = runtime.in(Scope.local()).sessionManagement().createSession(runtime.in(Scope.local()).sessionManagement().specOn(ADA, stored.id()));
            Session session = SessionRuntimeUnderneath.of(runtime).sessionService().findSession(opened.id()).orElseThrow();

            SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(session.id(), "One."));
            ManagedAgent current = runtime.in(Scope.local()).agentManagement().findAgent(stored.id()).orElseThrow();
            runtime.in(Scope.local()).agentManagement().update(stored.id(), current.version(), agent -> agent.withDefinition(
                    agent.definition().withInstructions("Second instructions.").withModel("model-two")));
            SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(session.id(), "Two."));

            assertThat(model.instructions()).hasSize(2);
            assertThat(model.instructions().get(1)).contains("First instructions.").doesNotContain("Second instructions.");
            assertThat(model.models()).containsExactly("model-one", "model-one");
        }
    }

    @Test
    void a_tool_the_installation_switches_off_after_the_session_began_is_not_offered_in_the_next_turn() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.contribute(ToolFactory.class, ToolFactory.of(
                Tool.of("lookup", "Looks up.", Schema.object(), arguments -> "found")));
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model)
                .dataDirectory(data).build()) {
            ManagedAgent stored = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                    AgentDefinition.of("helper", "any")
                            .withDescription("Helps.")
                            .withInstructions("You help.")
                            .withToolBindings(ToolBinding.of("lookup"))));
            SessionId session = runtime.in(Scope.local()).sessionManagement().createSession(runtime.in(Scope.local()).sessionManagement().specOn(ADA, stored.id())).id();

            SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(session, "One."));
            registry.get(ToolRepository.class).save("lookup", new ToolSettings(false, null, null));
            SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(session, "Two."));

            assertThat(model.offered().get(0)).contains("lookup");
            assertThat(model.offered().get(1)).as("the switch is the installation's, not the session's")
                    .doesNotContain("lookup");
        }
    }

    @Test
    void a_session_stored_when_it_followed_its_agent_is_read_and_takes_the_agent_as_it_is_at_its_next_turn()
            throws Exception {
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            ManagedAgent stored = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                    AgentDefinition.of("helper", "any")
                            .withDescription("Helps.")
                            .withInstructions("Current instructions.")));
            // As 0.9.0 kept such a session: the definition its last turn ran on, and the reference.
            Path file = data.resolve("local/sessions/old-chat/runtime-session.json");
            Files.createDirectories(file.getParent());
            Files.writeString(file, """
                    {"id": "old-chat", "userId": "ada", "parentId": null,
                     "agent": {"name": "helper", "description": "Helps.", "instructions": "Earlier instructions.",
                               "modelSettings": {"model": "any", "temperature": null, "maxOutputTokens": null,
                                                 "reasoningEffort": null, "extra": {}},
                               "tools": [], "maxRounds": 20, "metadata": {"id": "%s"}},
                     "metadata": {"agentId": "%s", "agent": "ref", "title": "Old chat"},
                     "createdAt": "2026-11-20T10:00:00Z"}
                    """.formatted(stored.id().value(), stored.id().value()));
            SessionId old = SessionId.of("old-chat");

            SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(old, "One."));
            edit(runtime, stored, "Later instructions.");
            SessionRuntimeUnderneath.of(runtime).turnService().run(TurnRequest.text(old, "Two."));

            assertThat(model.instructions()).hasSize(2).allSatisfy(seen ->
                    assertThat(seen).contains("Current instructions."));
            Session kept = SessionRuntimeUnderneath.of(runtime).sessionService().findSession(old).orElseThrow();
            assertThat(kept.metadata()).doesNotContainKey(ManagedSession.AGENT)
                    .containsKey(ManagedSession.AGENT_DIGEST).containsEntry(ManagedSession.TITLE, "Old chat");
            assertThat(outdated(runtime, old)).contains(SessionAgent.Outdated.AGENT_CHANGED);
        }
    }

    @Test
    void a_session_without_an_agent_is_refused_where_its_turn_is_submitted_and_so_is_one_that_is_not_there() {
        PluginRegistry registry = new DefaultPluginRegistry();
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model)
                .dataDirectory(data).build()) {
            SessionId agentless = SessionId.of("agentless");
            registry.get(SessionRepository.class).create(new Session(agentless, ADA, Optional.empty(), null,
                    Map.of(), Instant.now()));

            assertThatThrownBy(() -> SessionRuntimeUnderneath.of(runtime).turnService().submit(TurnRequest.text(agentless, "One."),
                    TurnListener.NOBODY)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("has no agent");
            assertThatThrownBy(() -> SessionRuntimeUnderneath.of(runtime).turnService().submit(TurnRequest.text(SessionId.of("gone"), "One."),
                    TurnListener.NOBODY)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("gone");
            assertThat(model.instructions()).as("no turn was set going").isEmpty();
        }
    }

    private static Optional<SessionAgent.Outdated> outdated(ManagementRuntime runtime, SessionId session) {
        return runtime.in(Scope.local()).sessionManagement().getSession(session).agent().orElseThrow().outdated();
    }

    private static void edit(ManagementRuntime runtime, ManagedAgent stored, String instructions) {
        ManagedAgent current = runtime.in(Scope.local()).agentManagement().findAgent(stored.id()).orElseThrow();
        runtime.in(Scope.local()).agentManagement().update(stored.id(), current.version(), agent -> agent.withDefinition(
                agent.definition().withInstructions(instructions)));
    }

    private static void awaitEnd(TurnService turns, TurnId id) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!turns.findTurn(id).orElseThrow().status().isFinal()) {
            assertThat(System.currentTimeMillis()).as("waited too long").isLessThan(deadline);
            Thread.sleep(10);
        }
    }

    /** Answers at once and keeps what every turn's model call was given. */
    private static final class RecordingModel implements ModelGateway {
        private final List<LlmPrompt> prompts = new CopyOnWriteArrayList<>();

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            if (!requestId.value().startsWith("session-title")) {
                prompts.add(prompt);
            }
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }

        List<String> instructions() {
            return prompts.stream().map(LlmPrompt::instructions).toList();
        }

        List<String> models() {
            return prompts.stream().map(prompt -> prompt.modelSettings().model()).toList();
        }

        List<List<String>> offered() {
            return prompts.stream().map(prompt -> prompt.tools().stream().map(ToolDefinition::name).toList()).toList();
        }
    }
}
