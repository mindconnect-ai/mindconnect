package ai.mindconnect.agent.session.builder;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import java.util.Map;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.adapter.tool.BuiltInTools;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolOutput;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.ToolResolver;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SessionToolResolver;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The built-in tools in a session work in its working directory; the directory given to
 * {@link BuiltInTools#in} is for a session without one. Runs in a surefire execution of its own,
 * with {@code mc-agent-loop-tools} and the file tools on the class path.
 */
class SessionRuntimeWithBuiltInToolsTest {

    private static final AgentDefinition READER = AgentDefinition.builder()
            .name("reader")
            .description("Reads.")
            .instructions("You read.")
            .model("any")
            .tools(List.of("file_read"))
            .build();

    private final ModelGateway silent = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt prompt, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            throw new IllegalStateException("no model call in this test");
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };

    @TempDir
    Path project;

    @TempDir
    Path fallback;

    @Test
    void a_file_tool_reads_in_the_sessions_working_directory_and_elsewhere_in_the_directory_the_tools_were_given()
            throws IOException {
        Files.writeString(project.resolve("notes.txt"), "from the project");
        Files.writeString(fallback.resolve("notes.txt"), "from the fallback");
        PluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(silent).registry(registry)
                .builtInTools(BuiltInTools.in(fallback)).without(SessionTitleGeneratorPlugin.class).build()) {
            Session inProject = runtime.sessionService().open(SessionSpec.of(READER).inDirectory(project));
            Session elsewhere = runtime.sessionService().open(SessionSpec.of(READER));

            assertThat(inProject.metadata()).containsEntry("workingDirectory", project.toString());
            assertThat(read(registry, inProject)).contains("from the project");
            assertThat(read(registry, elsewhere)).contains("from the fallback");
        }
    }

    @Test
    void a_file_tool_reaches_the_sessions_additional_directories_by_absolute_path(@TempDir Path library)
            throws IOException {
        Files.writeString(library.resolve("lib.txt"), "from the library");
        PluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(silent).registry(registry)
                .builtInTools(BuiltInTools.in(fallback)).without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(READER).withDirectories(
                    new SessionDirectories(Optional.of(project), List.of(library))));

            assertThat(read(registry, session, library.resolve("lib.txt").toString())).contains("from the library");
        }
    }

    @Test
    void the_built_in_tools_that_change_things_need_approval_and_the_ones_that_read_do_not() {
        List<String> changing = List.of("bash", "file_write", "file_edit", "process_kill");
        List<String> reading = List.of("file_read", "file_list", "glob", "grep", "process_list");
        AgentDefinition worker = AgentDefinition.builder()
                .name("worker")
                .description("Works.")
                .instructions("You work.")
                .model("any")
                .tools(Stream.concat(changing.stream(), reading.stream()).toList())
                .build();
        PluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(silent).registry(registry)
                .builtInTools(BuiltInTools.in(fallback)).without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(worker));
            ToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class))
                    .forSession(worker, session);

            changing.forEach(name -> assertThat(tools.resolve(name).orElseThrow().needsApproval()).as(name).isTrue());
            reading.forEach(name -> assertThat(tools.resolve(name).orElseThrow().needsApproval()).as(name).isFalse());
        }
    }

    @Test
    void an_agents_binding_shapes_a_built_in_tool_as_it_does_one_handed_over_in_code() throws IOException {
        Files.writeString(fallback.resolve("notes.txt"), "from the notes");
        AgentDefinition noteReader = AgentDefinition.builder()
                .name("notes")
                .description("Reads notes.")
                .instructions("You read notes.")
                .model("any")
                .toolBindings(ToolBinding.of("read_notes").forTool("file_read").withFixedParameter("path", "notes.txt"))
                .build();
        PluginRegistry registry = new DefaultPluginRegistry();

        try (SessionRuntime runtime = new SessionRuntimeBuilder().modelGateway(silent).registry(registry)
                .builtInTools(BuiltInTools.in(fallback)).without(SessionTitleGeneratorPlugin.class).build()) {
            Session session = runtime.sessionService().open(SessionSpec.of(noteReader));
            ToolResolver tools = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class))
                    .forSession(noteReader, session);
            Tool readNotes = tools.resolve("read_notes").orElseThrow();

            assertThat(readNotes.definition().parametersSchema().get("properties")).asInstanceOf(InstanceOfAssertFactories.MAP)
                    .doesNotContainKey("path");
            assertThat(((ToolOutput.Completed) readNotes.execute(ToolCall.of("c1", "read_notes", Map.of()))).text())
                    .contains("from the notes");
        }
    }

    private static String read(PluginRegistry registry, Session session) {
        return read(registry, session, "notes.txt");
    }

    private static String read(PluginRegistry registry, Session session, String path) {
        ToolOutput output = SessionToolResolver.combinedEachTime(() -> registry.all(SessionToolResolver.class))
                .forSession(READER, session).resolve("file_read").orElseThrow()
                .execute(ToolCall.of("c1", "file_read", Map.of("path", path)));
        return ((ToolOutput.Completed) output).text();
    }
}
