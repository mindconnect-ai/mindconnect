package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.ManagementPlugin;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SubAgentInheritance;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A session on a stored agent that hands work to a stored sub-agent: the sub-agent's session runs on
 * the sub-agent, not on the stored agent its caller was opened on.
 */
@Timeout(30)
class StoredSubAgentTest {

    @TempDir
    Path data;

    @Test
    void the_sub_agent_of_a_session_on_a_stored_agent_runs_on_its_own_definition() {
        InstructionsModel model = new InstructionsModel();
        try (ManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .build()) {
            runtime.agentManagement().create(ManagedAgent.of(
                    AgentDefinition.builder()
                            .name("researcher")
                            .description("Researches.")
                            .instructions("Researcher instructions.")
                            .model("any")
                            .build()));
            ManagedAgent lead = runtime.agentManagement().create(ManagedAgent.of(
                    AgentDefinition.builder()
                            .name("lead")
                            .description("Leads.")
                            .instructions("Lead instructions.")
                            .model("any")
                            .subAgents(List.of("researcher"))
                            .build()));
            ManagedSession opened = runtime.sessionManagement().open(runtime.sessionManagement().specOn(UserId.of("ada"), lead.id()));
            Session session = runtime.sessionRuntime().sessionService().findSession(opened.id()).orElseThrow();

            runtime.turnService().ask(session.id(), "Research it.");

            assertThat(model.instructions).hasSizeGreaterThanOrEqualTo(3);
            assertThat(model.instructions.get(0)).contains("Lead instructions.");
            assertThat(model.instructions.get(1)).as("the sub-agent's turn")
                    .contains("Researcher instructions.").doesNotContain("Lead instructions.");
        }
    }

    @Test
    void the_management_plugin_on_a_plain_session_builder_brings_the_same_rule() {
        InstructionsModel model = new InstructionsModel();
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = plainRuntime(registry, model, null)) {
            leadAsksResearcher(registry, runtime);
        }

        assertThat(model.instructions.get(1)).as("the sub-agent's turn")
                .contains("Researcher instructions.").doesNotContain("Lead instructions.");
    }

    @Test
    void an_applications_own_rule_wins_over_the_management_plugins() {
        InstructionsModel model = new InstructionsModel();
        PluginRegistry registry = new DefaultPluginRegistry();
        try (SessionRuntime runtime = plainRuntime(registry, model, key -> true)) {
            ManagedSession lead = leadAsksResearcher(registry, runtime);

            SessionManagement sessions = registry.get(SessionManagement.class);
            assertThat(sessions.getChildren(lead.id())).singleElement().satisfies(child ->
                    assertThat(child.metadata()).as("everything inherited, the stored agent's id too")
                            .containsEntry(ManagedSession.AGENT_ID, lead.agentId().orElseThrow().value()));
        }
        // What a session runs on is its own definition, whatever its metadata names.
        assertThat(model.instructions.get(1)).contains("Researcher instructions.");
    }

    /** A session runtime with the management plugin and nothing of the installation's assembly. */
    private static SessionRuntime plainRuntime(PluginRegistry registry, ModelGateway model, SubAgentInheritance own) {
        ScopeSupplier scope = ScopeSupplier.fixed(Scope.of(new Namespace("test")));
        return new SessionRuntimeBuilder()
                .registry(registry)
                .modelGateway(model)
                .plugin(Plugin.of("application", into -> {
                    into.provide(ScopeSupplier.class, () -> scope);
                    if (own != null) {
                        into.provide(SubAgentInheritance.class, () -> own);
                    }
                }))
                .plugin(new ManagementPlugin())
                .build();
    }

    private static ManagedSession leadAsksResearcher(PluginRegistry registry, SessionRuntime runtime) {
        AgentManagement agents = registry.get(AgentManagement.class);
        SessionManagement sessions = registry.get(SessionManagement.class);
        agents.create(ManagedAgent.of(AgentDefinition.builder()
                .name("researcher")
                .description("Researches.")
                .instructions("Researcher instructions.")
                .model("any")
                .build()));
        ManagedAgent lead = agents.create(ManagedAgent.of(
                AgentDefinition.builder()
                        .name("lead")
                        .description("Leads.")
                        .instructions("Lead instructions.")
                        .model("any")
                        .subAgents(List.of("researcher"))
                        .build()));
        ManagedSession opened = sessions.open(sessions.specOn(UserId.of("ada"), lead.id()));
        runtime.turnService().ask(opened.id(), "Research it.");
        return opened;
    }

    /** The lead hands out once, everyone else answers; keeps the instructions of every turn's model call. */
    private static final class InstructionsModel implements ModelGateway {
        private final List<String> instructions = new CopyOnWriteArrayList<>();

        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            if (requestId.value().startsWith("session-title")) {
                return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
            }
            instructions.add(prompt.instructions());
            TurnMessage answer = instructions.size() == 1
                    ? TurnMessage.toolCalls(List.of(ToolCall.of("r1", "run_agent",
                            Map.of("name", "researcher", "message", "Research it."))))
                    : TurnMessage.assistant("Done.");
            return LlmAnswer.of(List.of(answer), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }
}
