package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.namespace.plugin.NamespacePlugin;
import ai.mindconnect.agent.scope.Scope;

/** An installation on files, put together by the builder alone, with a model the test speaks for. */
@Timeout(20)
class ManagementRuntimeBuilderTest {

    private static final String ANSWER = "Answered.";
    private static final AgentDefinition ASSISTANT = AgentDefinition.of("assistant", "any")
            .withDescription("Helps.")
            .withInstructions("You help.");

    @TempDir
    Path data;

    private LocalManagementRuntime runtime() {
        return new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer(ANSWER)).dataDirectory(data).build();
    }

    @Test
    void a_built_runtime_answers_in_a_session() {
        try (LocalManagementRuntime runtime = runtime()) {
            Session session = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ASSISTANT));

            assertThat(SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Hello?")).isEqualTo(ANSWER);
            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(session.id())).isNotNull();
        }
    }

    @Test
    void an_agent_created_through_the_management_is_found_after_a_rebuild_on_the_same_data_directory() {
        ManagedAgent created;
        try (LocalManagementRuntime before = runtime()) {
            created = before.in(Scope.local()).agentManagement().create(ManagedAgent.of(ASSISTANT));
            assertThat(before.in(Scope.local()).agentManagement().findAgentByName("assistant")).map(ManagedAgent::id).contains(created.id());
        }

        try (LocalManagementRuntime after = runtime()) {
            assertThat(after.in(Scope.local()).agentManagement().findAgentById(created.id())).map(agent -> agent.definition().name()).contains("assistant");
        }
    }

    @Test
    void a_home_holds_the_data_and_the_users_files_and_a_session_is_offered_its_projects_agents(
            @TempDir Path home, @TempDir Path project) throws IOException {
        Files.writeString(home.resolve("AGENTS.md"), "Answer in haiku.");
        Files.createDirectories(home.resolve("skills/commit-message"));
        Files.writeString(home.resolve("skills/commit-message/SKILL.md"), """
                ---
                name: commit-message
                description: How the user writes commit messages
                ---
                Imperative subject line.
                """);
        Files.writeString(home.resolve("settings.json"), "{\"temperature\": 0.3}");
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/helper.md"), "---\ndescription: Helps from home\n---\nYou help from home.");
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        Files.writeString(project.resolve(".mindconnect/agents/verifier.md"),
                "---\ndescription: Checks the build\n---\nYou verify.");
        ScriptedModel model = new ScriptedModel().alwaysAnswer(ANSWER);

        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = SessionRuntimeUnderneath.of(runtime)
                    .sessionService().createSession(SessionSpec.of(ASSISTANT).inDirectory(project));
            SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Hello?");
        }

        LlmPrompt asked = model.requests().stream().filter(request -> request.instructions().startsWith("You help."))
                .findFirst().orElseThrow().prompt();
        assertThat(asked.instructions()).contains("Answer in haiku.", "commit-message");
        assertThat(asked.modelSettings().temperature()).isEqualTo(0.3);
        assertThat(asked.tools()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("verifier", "helper");
        assertThat(home.resolve("data")).isDirectory();
    }

    @Test
    void a_runtime_without_a_data_directory_is_refused() {
        assertThatThrownBy(() -> new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer(ANSWER)).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("dataDirectory");
    }

    /** A program started per command leaves the title out: its call in the background would be cut off at the end. */
    @Test
    void a_default_plugin_of_the_sessions_left_out_is_not_installed() throws InterruptedException {
        AtomicInteger titleCalls = new AtomicInteger();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                if (requestId.value().startsWith("session-title")) {
                    titleCalls.incrementAndGet();
                }
                return LlmAnswer.of(List.of(TurnMessage.assistant(ANSWER)), Usage.of(10, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(model).dataDirectory(data)
                .without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = SessionRuntimeUnderneath.of(runtime).sessionService().createSession(SessionSpec.of(ASSISTANT));
            assertThat(SessionRuntimeUnderneath.of(runtime).turnService().ask(session.id(), "Hello?")).isEqualTo(ANSWER);
            Thread.sleep(300);

            assertThat(titleCalls).hasValue(0);
            assertThat(runtime.in(Scope.local()).sessionManagement().getSession(session.id()).title()).isEmpty();
        }
    }

    /** As a host does with its own users or namespaces: the kind is left out of the installation's, the host's own one stays. */
    @Test
    void a_plugin_of_a_kind_left_out_that_the_program_hands_over_is_installed() {
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().modelGateway(new ScriptedModel().alwaysAnswer(ANSWER))
                .dataDirectory(data).without(NamespacePlugin.class).plugin(new NamespacePlugin()).build()) {
            assertThat(runtime.namespaceService().getNamespaces()).isNotNull();
        }
    }
}
