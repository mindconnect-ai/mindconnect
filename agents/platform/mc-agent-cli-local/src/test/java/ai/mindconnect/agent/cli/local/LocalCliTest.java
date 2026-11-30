package ai.mindconnect.agent.cli.local;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.session.api.port.in.SessionRuntime;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The harness with a scripted model and a scripted user, on real files in a temporary home and project. */
class LocalCliTest {

    @TempDir
    Path home;
    @TempDir
    Path project;

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    private final List<LlmPrompt> requests = new CopyOnWriteArrayList<>();
    private final ByteArrayOutputStream printed = new ByteArrayOutputStream();
    private SessionRuntime runtime;

    @BeforeEach
    void start() {
        runtime = LocalCliApplication.installation().home(home)
                .modelGateway(new ModelGateway() {
                    @Override
                    public synchronized LlmAnswer ask(String requestId, String sessionId, LlmPrompt request, TurnEventListener events) {
                        // The title a session is given in the background is none of the script's business.
                        if (requestId.startsWith("session-title")) {
                            return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), new Usage(1, 1));
                        }
                        requests.add(request);
                        return LlmAnswer.of(List.of(script.pop()), new Usage(10, 1));
                    }

                    @Override
                    public void cancel(String requestId) {
                    }
                })
                .build();
    }

    @AfterEach
    void stop() {
        runtime.close();
    }

    @Test
    void the_built_in_agent_reads_a_file_of_the_project_without_asking() throws IOException {
        Files.writeString(project.resolve("README.md"), "A project about owls.");
        script.add(call("c1", "file_read", Map.of("path", "README.md")));
        script.add(TurnMessage.assistant("It is about owls."));

        converse(LocalAgentResolver.DEFAULT_AGENT, "What is this?\n");

        assertThat(output()).contains("It is about owls.").doesNotContain("Allow");
        // The file tool numbers the lines it reads.
        assertThat(requests.get(1).history()).extracting(TurnMessage::text)
                .anySatisfy(text -> assertThat(text).contains("A project about owls."));
    }

    @Test
    void writing_a_file_asks_the_user_and_always_holds_for_the_rest_of_the_session() {
        script.add(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        script.add(TurnMessage.assistant("Written."));
        script.add(call("c2", "file_write", Map.of("path", "more.txt", "content", "again")));
        script.add(TurnMessage.assistant("Written again."));

        converse(LocalAgentResolver.DEFAULT_AGENT, "Take a note\na\nAnother\n");

        assertThat(output()).contains("Allow file_write", "Written.", "Written again.");
        assertThat(output().split("Allow file_write", -1)).hasSize(2);
        assertThat(project.resolve("notes.txt")).hasContent("hello");
        assertThat(project.resolve("more.txt")).hasContent("again");
    }

    @Test
    void always_is_written_to_the_homes_settings_file_under_the_project_and_holds_after_a_restart() {
        script.add(call("c1", "file_write", Map.of("path", "notes.txt", "content", "hello")));
        script.add(TurnMessage.assistant("Written."));
        converse(LocalAgentResolver.DEFAULT_AGENT, "Take a note\na\n");
        stop();
        start();
        script.add(call("c2", "file_write", Map.of("path", "more.txt", "content", "again")));
        script.add(TurnMessage.assistant("Written again."));

        converse(LocalAgentResolver.DEFAULT_AGENT, "Another\n");

        assertThat(output().split("Allow file_write", -1)).hasSize(2);
        assertThat(home.resolve("settings.json")).content().contains(project.toString(), "file_write");
        assertThat(project.resolve(".mindconnect/settings.json")).doesNotExist();
        assertThat(project.resolve("more.txt")).hasContent("again");
    }

    @Test
    void an_agent_and_a_skill_from_the_projects_mindconnect_folder_are_used() throws IOException {
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        Files.writeString(project.resolve(".mindconnect/agents/reviewer.md"), """
                ---
                description: Reviews code
                tools: file_read
                ---
                You review code.
                """.stripIndent().stripLeading());
        Files.createDirectories(project.resolve(".mindconnect/skills/style"));
        Files.writeString(project.resolve(".mindconnect/skills/style/SKILL.md"), """
                ---
                description: The house style
                ---
                Use tabs.
                """.stripIndent().stripLeading());
        script.add(TurnMessage.assistant("Looks fine."));

        converse("reviewer", "Review it\n");

        LlmPrompt asked = requests.get(0);
        assertThat(asked.instructions()).startsWith("You review code.").contains("style: The house style");
        assertThat(asked.tool()).extracting(ToolDefinition::name)
                .contains("file_read", "skill").doesNotContain("file_write", "bash");
        assertThat(output()).contains("Looks fine.");
    }

    @Test
    void an_agent_from_the_home_is_selectable_and_a_project_agent_of_the_same_name_wins() throws IOException {
        Files.createDirectories(home.resolve("agents"));
        Files.writeString(home.resolve("agents/helper.md"), "You help from home.");
        Files.writeString(home.resolve("agents/reviewer.md"), "You review from home.");
        Files.createDirectories(project.resolve(".mindconnect/agents"));
        Files.writeString(project.resolve(".mindconnect/agents/reviewer.md"), "You review for the project.");
        script.add(TurnMessage.assistant("Helped."));
        script.add(TurnMessage.assistant("Reviewed."));

        converse("helper", "Help\n");
        converse("reviewer", "Review\n");

        assertThat(requests.get(0).instructions()).startsWith("You help from home.");
        assertThat(requests.get(1).instructions()).startsWith("You review for the project.");
    }

    private void converse(String agent, String typed) {
        Session session = runtime.sessionService().open(SessionSpec.of(
                new LocalAgentResolver(home).resolve(agent, project)).inDirectory(project));
        new LocalCli(runtime, session, new BufferedReader(new StringReader(typed)),
                new PrintStream(printed, true, StandardCharsets.UTF_8)).converse();
    }

    private String output() {
        return printed.toString(StandardCharsets.UTF_8);
    }

    private static TurnMessage call(String callId, String toolName, Map<String, Object> arguments) {
        return TurnMessage.toolCalls(List.of(new ToolCall(callId, toolName, arguments)));
    }
}
