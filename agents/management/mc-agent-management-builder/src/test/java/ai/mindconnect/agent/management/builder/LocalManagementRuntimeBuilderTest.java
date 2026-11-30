package ai.mindconnect.agent.management.builder;

import static org.assertj.core.api.Assertions.assertThat;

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
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.management.api.port.in.ManagementRuntime;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionSpec;

/** The local installation reads the files of its home and of the project a session works in. */
@Timeout(20)
class LocalManagementRuntimeBuilderTest {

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

        try (ManagementRuntime runtime = new LocalManagementRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(CODER).inDirectory(project));
            runtime.sessionRuntime().ask(session, "Hello?");
        }

        LlmPrompt asked = model.prompts.get(0);
        assertThat(asked.instructions()).contains("Answer in haiku.", "commit-message");
        assertThat(asked.tool()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("verifier");
        assertThat(home.resolve("data")).isDirectory();
    }

    @Test
    void the_homes_settings_apply_and_the_projects_settings_are_stronger() throws IOException {
        write(home.resolve("settings.json"), """
                {"model": "home-model", "temperature": 0.3, "permissions": {"deny": ["bash", "grep"]}}""");
        write(project.resolve(".mindconnect/settings.json"), """
                {"model": "project-model", "permissions": {"allow": ["grep"]}}""");
        AgentDefinition searcher = new AgentDefinition("searcher", "Searches.", "You search.", ModelSettings.NONE,
                ToolBinding.allOf("grep", "bash"), 5, Map.of());
        AnsweringModel model = new AnsweringModel();

        try (ManagementRuntime runtime = new LocalManagementRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(searcher).inDirectory(project));
            runtime.sessionRuntime().ask(session, "Hello?");
        }

        LlmPrompt asked = model.prompts.get(0);
        assertThat(asked.tool()).extracting(ToolDefinition::name).contains("grep").doesNotContain("bash");
        assertThat(asked.modelSettings().model()).isEqualTo("project-model");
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

        try (ManagementRuntime runtime = new LocalManagementRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionRuntime().sessionService().open(SessionSpec.of(CODER).inDirectory(project));
            runtime.sessionRuntime().ask(session, "Hello?");
        }

        assertThat(asked.get(0).tool()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("helper", "reviewer");
        assertThat(asked).extracting(LlmPrompt::instructions)
                .anySatisfy(instructions -> assertThat(instructions).startsWith("You review for the project."))
                .noneSatisfy(instructions -> assertThat(instructions).startsWith("You review from home."));
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
