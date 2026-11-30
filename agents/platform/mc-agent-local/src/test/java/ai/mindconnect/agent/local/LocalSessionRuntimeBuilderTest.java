package ai.mindconnect.agent.local;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ModelSettings;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.llm.management.api.domain.LlmConfig;
import ai.mindconnect.llm.management.api.domain.StandardLlmModelProvider;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;

/** The local runtime reads the files of its home and of the project a session works in. */
@Timeout(20)
class LocalSessionRuntimeBuilderTest {

    private static final AgentDefinition CODER = AgentDefinition.of("coder", "Codes.", "You code.");

    @TempDir
    Path home;
    @TempDir
    Path project;

    @Test
    void a_session_reads_the_homes_instructions_and_skill_and_is_offered_the_projects_agent() throws IOException {
        write(home.resolve("AGENTS.md"), "Answer in haiku.");
        write(home.resolve("skills/commit-message/SKILL.md"), """
                ---
                name: commit-message
                description: How the user writes commit messages
                ---
                Imperative subject line.
                """);
        write(project.resolve(".mindconnect/agents/verifier.md"), "---\ndescription: Checks the build\n---\nYou verify.");
        AnsweringModel model = new AnsweringModel();

        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));
            runtime.ask(session, "Hello?");
        }

        LlmPrompt asked = model.prompts.get(0);
        assertThat(asked.instructions()).contains("Answer in haiku.", "commit-message");
        assertThat(asked.tool()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("verifier");
        assertThat(home.resolve("data")).isDirectory();
    }

    @Test
    void the_homes_settings_apply_and_the_projects_settings_only_narrow() throws IOException {
        write(home.resolve("settings.json"), """
                {"model": "home-model", "temperature": 0.3, "permissions": {"deny": ["bash"]}}""");
        write(project.resolve(".mindconnect/settings.json"), """
                {"model": "project-model", "permissions": {"allow": ["bash"], "deny": ["grep"]}}""");
        AgentDefinition searcher = new AgentDefinition("searcher", "Searches.", "You search.", ModelSettings.NONE,
                ToolBinding.allOf("grep", "bash"), 5, Map.of());
        AnsweringModel model = new AnsweringModel();

        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(searcher).inDirectory(project));
            runtime.ask(session, "Hello?");
        }

        LlmPrompt asked = model.prompts.get(0);
        assertThat(asked.tool()).extracting(ToolDefinition::name).doesNotContain("bash", "grep");
        assertThat(asked.modelSettings().model()).isEqualTo("home-model");
        assertThat(asked.modelSettings().temperature()).isEqualTo(0.3);
    }

    @Test
    void a_home_agent_is_offered_and_a_project_agent_of_the_same_name_stands_in_for_it() throws IOException {
        write(home.resolve("agents/helper.md"), "You help from home.");
        write(home.resolve("agents/reviewer.md"), "You review from home.");
        write(project.resolve(".mindconnect/agents/reviewer.md"), "You review for the project.");
        List<LlmPrompt> asked = new CopyOnWriteArrayList<>();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
                if (requestId.startsWith("session-title")) {
                    return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), new Usage(1, 1));
                }
                asked.add(request);
                boolean callsReviewer = request.instructions().startsWith("You code.")
                        && request.history().stream().noneMatch(message -> message.type() == TurnMessage.Type.TOOL_RESULT);
                return LlmAnswer.of(List.of(callsReviewer
                        ? TurnMessage.toolCalls(List.of(new ToolCall("c1", "run_agent",
                                Map.of("name", "reviewer", "message", "Review it."))))
                        : TurnMessage.assistant("Done.")), new Usage(10, 1));
            }

            @Override
            public void cancel(String requestId) {
            }
        };

        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(CODER).inDirectory(project));
            runtime.ask(session, "Hello?");
        }

        assertThat(asked.get(0).tool()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("helper", "reviewer");
        assertThat(asked).extracting(LlmPrompt::instructions)
                .anySatisfy(instructions -> assertThat(instructions).startsWith("You review for the project."))
                .noneSatisfy(instructions -> assertThat(instructions).startsWith("You review from home."));
    }

    @Test
    void always_lands_in_the_homes_settings_under_the_project_and_holds_after_a_rebuild() throws IOException {
        AgentDefinition writer = new AgentDefinition("writer", "Writes.", "You write.", ModelSettings.NONE,
                ToolBinding.allOf("file_write"), 5, Map.of());
        List<Integer> calls = new CopyOnWriteArrayList<>();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
                if (requestId.startsWith("session-title")) {
                    return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), new Usage(1, 1));
                }
                calls.add(1);
                boolean written = request.history().stream()
                        .anyMatch(message -> message.type() == TurnMessage.Type.TOOL_RESULT);
                return LlmAnswer.of(List.of(written ? TurnMessage.assistant("Written.")
                        : TurnMessage.toolCalls(List.of(new ToolCall("c" + calls.size(), "file_write",
                                Map.of("path", "notes.txt", "content", "hello"))))), new Usage(10, 1));
            }

            @Override
            public void cancel(String requestId) {
            }
        };

        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home)
                .permissionRule(PermissionRule.ask("file_write")).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(writer).inDirectory(project));
            Turn asking = runtime.start(session, "Take a note.");
            assertThat(asking.waitsForAnswer()).isTrue();
            runtime.resume(asking, InterruptionAnswer.approveAlways(asking.interruptions().get(0).id()));
        }
        try (SessionRuntime runtime = new LocalSessionRuntimeBuilder().modelGateway(model).home(home)
                .permissionRule(PermissionRule.ask("file_write")).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(writer).inDirectory(project));
            assertThat(runtime.ask(session, "Another note.")).isEqualTo("Written.");
        }

        assertThat(home.resolve("settings.json")).content().contains("\"projects\"",
                project.toAbsolutePath().normalize().toString(), "file_write");
        assertThat(project.resolve(".mindconnect/settings.json")).doesNotExist();
    }

    @Test
    void a_model_the_homes_settings_name_but_no_config_is_called_is_refused_naming_the_file() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": \"nobody-has-it\"}");
        LlmConfig config = LlmConfig.builder().name("fast").provider(StandardLlmModelProvider.OPENAI).model("gpt-5.4-mini").build();

        assertThatThrownBy(() -> new LocalSessionRuntimeBuilder().model(config).home(home).build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(home.resolve("settings.json").toString()).hasMessageContaining("nobody-has-it");
    }

    @Test
    void a_field_of_the_wrong_type_in_the_homes_settings_is_refused_naming_file_and_field() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": 42}");

        assertThatThrownBy(() -> new LocalSessionRuntimeBuilder().modelGateway(new AnsweringModel()).home(home).build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(home.resolve("settings.json").toString()).hasMessageContaining("'model'");
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
