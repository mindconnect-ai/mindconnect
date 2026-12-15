package ai.mindconnect.agent.session.directory.builder;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.PermissionMode;
import ai.mindconnect.agent.session.domain.TurnRequest;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.adapter.scripted.ScriptedModel;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.PermissionEffect;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionHook;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnAdmission;
import ai.mindconnect.agent.session.domain.TurnRefusedException;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.schema.Schema;

/** The runtime set up from directories reads the files of its home and of the project a session works in. */
@Timeout(20)
class DirectorySessionRuntimeBuilderTest {

    private static final String ANSWER = "Answered.";
    private static final AgentDefinition CODER = AgentDefinition.of("coder", "any")
            .withDescription("Codes.")
            .withInstructions("You code.");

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
        ScriptedModel model = answering();

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(CODER).inDirectory(project));
            runtime.turnService().ask(session.id(), "Hello?");
        }

        ScriptedModel.Request asked = model.requests().get(0);
        assertThat(asked.instructions()).contains("Answer in haiku.", "commit-message");
        assertThat(asked.tools()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("verifier");
        assertThat(home.resolve("data")).isDirectory();
    }

    @Test
    void the_homes_settings_apply_and_the_projects_settings_only_narrow() throws IOException {
        write(home.resolve("settings.json"), """
                {"model": "home-model", "temperature": 0.3, "permissions": {"deny": ["bash"]}}""");
        write(project.resolve(".mindconnect/settings.json"), """
                {"model": "project-model", "permissions": {"allow": ["bash"], "deny": ["grep"]}}""");
        AgentDefinition searcher = AgentDefinition.of("searcher", "any")
                .withDescription("Searches.")
                .withInstructions("You search.")
                .withToolBindings(ToolBinding.allOf("grep", "bash"))
                .withMaxRounds(5);
        ScriptedModel model = answering();

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(searcher).inDirectory(project));
            runtime.turnService().ask(session.id(), "Hello?");
        }

        ScriptedModel.Request asked = model.requests().get(0);
        assertThat(asked.tools()).extracting(ToolDefinition::name).doesNotContain("bash", "grep");
        assertThat(asked.prompt().modelSettings().model()).as("the agent's own model over the settings'")
                .isEqualTo("any");
        assertThat(asked.prompt().modelSettings().temperature()).isEqualTo(0.3);
    }

    @Test
    void a_home_agent_is_offered_and_a_project_agent_of_the_same_name_stands_in_for_it() throws IOException {
        write(home.resolve("agents/helper.md"), "You help from home.");
        write(home.resolve("agents/reviewer.md"), "You review from home.");
        write(project.resolve(".mindconnect/agents/reviewer.md"), "You review for the project.");
        List<LlmPrompt> asked = new CopyOnWriteArrayList<>();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                if (requestId.value().startsWith("session-title")) {
                    return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
                }
                asked.add(request);
                boolean callsReviewer = request.instructions().startsWith("You code.")
                        && request.history().stream().noneMatch(message -> message.type() == TurnMessage.Type.TOOL_RESULT);
                return LlmAnswer.of(List.of(callsReviewer
                        ? TurnMessage.toolCalls(List.of(ToolCall.of("c1", "run_agent",
                                Map.of("name", "reviewer", "message", "Review it."))))
                        : TurnMessage.assistant("Done.")), Usage.of(10, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(CODER).inDirectory(project));
            runtime.turnService().ask(session.id(), "Hello?");
        }

        assertThat(asked.get(0).tools()).filteredOn(tool -> tool.name().equals("run_agent")).singleElement()
                .extracting(ToolDefinition::description).asString().contains("helper", "reviewer");
        assertThat(asked).extracting(LlmPrompt::instructions)
                .anySatisfy(instructions -> assertThat(instructions).startsWith("You review for the project."))
                .noneSatisfy(instructions -> assertThat(instructions).startsWith("You review from home."));
    }

    @Test
    void an_approval_for_the_session_holds_in_it_and_writes_nothing_into_the_homes_settings() throws IOException {
        AgentDefinition writer = AgentDefinition.of("writer", "any")
                .withDescription("Writes.")
                .withInstructions("You write.")
                .withToolBindings(ToolBinding.allOf("file_write"))
                .withMaxRounds(5);
        List<Integer> calls = new CopyOnWriteArrayList<>();
        ModelGateway model = new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                if (requestId.value().startsWith("session-title")) {
                    return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
                }
                calls.add(1);
                boolean written = request.history().stream()
                        .anyMatch(message -> message.type() == TurnMessage.Type.TOOL_RESULT);
                return LlmAnswer.of(List.of(written ? TurnMessage.assistant("Written.")
                        : TurnMessage.toolCalls(List.of(ToolCall.of("c" + calls.size(), "file_write",
                                Map.of("path", "notes.txt", "content", "hello"))))), Usage.of(10, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };

        // file_write changes things: it asks, and an approval for the session counts.
        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home).build()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(writer).inDirectory(project));
            Turn asking = runtime.turnService().run(TurnRequest.text(session.id(), "Take a note."));
            assertThat(asking.waitsForAnswer()).isTrue();
            runtime.turnService().resume(asking.id(), List.of(InterruptionAnswer.approveForSession(asking.interruptions().get(0).id())));
            assertThat(runtime.turnService().ask(session.id(), "Another note.")).isEqualTo("Written.");

            Session other = runtime.sessionService().createSession(SessionSpec.of(writer).inDirectory(project));
            assertThat(runtime.turnService().run(TurnRequest.text(other.id(), "A note elsewhere.")).waitsForAnswer()).as("another session asks").isTrue();
        }

        assertThat(home.resolve("settings.json")).doesNotExist();
        assertThat(project.resolve(".mindconnect/settings.json")).doesNotExist();
    }

    @Test
    void a_model_the_homes_settings_name_but_no_config_is_called_is_refused_naming_the_file() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": \"nobody-has-it\"}");
        LlmConfig config = LlmConfig.of("fast", StandardLlmModelProvider.OPENAI, "gpt-5.4-mini");

        assertThatThrownBy(() -> new DirectorySessionRuntimeBuilder().model(config).home(home).build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(home.resolve("settings.json").toString()).hasMessageContaining("nobody-has-it");
    }

    @Test
    void a_field_of_the_wrong_type_in_the_homes_settings_is_refused_naming_file_and_field() throws IOException {
        write(home.resolve("settings.json"), "{\"model\": 42}");

        assertThatThrownBy(() -> new DirectorySessionRuntimeBuilder().modelGateway(answering()).home(home).build())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(home.resolve("settings.json").toString()).hasMessageContaining("'model'");
    }

    @Test
    void an_own_tool_is_offered_beside_the_built_in_tools_and_wins_a_name_it_shares_with_one() throws IOException {
        Tool ticket = Tool.of("look_up_ticket", "Looks a ticket up.", Schema.object(), arguments -> "Ticket open.");
        Tool bash = Tool.of("bash", "Our own shell.", Schema.object(), arguments -> "Our own bash ran.");
        AgentDefinition coder = CODER.withTools(List.of("look_up_ticket", "bash", "file_read"));
        List<LlmPrompt> asked = new CopyOnWriteArrayList<>();
        ModelGateway model = callingFirst(ToolCall.of("c1", "bash", Map.of("command", "ls")), asked);

        String answer;
        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .tool(ticket, bash).build()) {
            answer = runtime.turnService().ask(runtime.sessionService().createSession(SessionSpec.of(coder).inDirectory(project)).id(), "List.");
        }

        assertThat(answer).isEqualTo("Our own bash ran.");
        assertThat(asked.get(0).tools()).extracting(ToolDefinition::name)
                .contains("look_up_ticket", "file_read").containsOnlyOnce("bash");
        assertThat(asked.get(0).tools()).filteredOn(tool -> tool.name().equals("bash")).singleElement()
                .extracting(ToolDefinition::description).isEqualTo("Our own shell.");
    }

    @Test
    void a_skill_given_in_code_is_offered_beside_the_homes_and_wins_a_name_it_shares_with_one() throws IOException {
        write(home.resolve("skills/commit-message/SKILL.md"), """
                ---
                name: commit-message
                description: The home's way of writing commit messages
                ---
                Imperative subject line.
                """);
        write(home.resolve("skills/release-notes/SKILL.md"), """
                ---
                name: release-notes
                description: How release notes are written
                ---
                One line per change.
                """);
        ScriptedModel model = answering();

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .skill(SkillDefinition.of("commit-message", "The company's way of writing commit messages",
                        "Start with the ticket number."))
                .build()) {
            runtime.turnService().ask(runtime.sessionService().createSession(SessionSpec.of(CODER).inDirectory(project)).id(), "Hello?");
        }

        assertThat(model.requests().get(0).instructions())
                .contains("The company's way of writing commit messages", "release-notes")
                .doesNotContain("The home's way of writing commit messages");
    }

    @Test
    void a_session_store_of_the_files_name_preferred_replaces_the_files() throws IOException {
        Plugin inMemory = new Plugin() {
            @Override
            public String name() {
                return "session-repository-file";
            }

            @Override
            public String implementation() {
                return "in-memory";
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.provide(SessionRepository.class,
                        () -> new InMemorySessionRepository(registry.get(ScopeSupplier.class)));
                registry.provide(SessionMessageRepository.class,
                        () -> new InMemorySessionMessageRepository(registry.get(ScopeSupplier.class), Clock.systemUTC()));
            }
        };

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(answering()).home(home)
                .plugin(inMemory).preferPlugin("session-repository-file", "in-memory").build()) {
            assertThat(runtime.turnService().ask(runtime.sessionService().createSession(SessionSpec.of(CODER)).id(), "Hello?"))
                    .isEqualTo(ANSWER);
        }

        try (Stream<Path> files = Files.walk(home)) {
            assertThat(files.filter(Files::isRegularFile)).isEmpty();
        }
    }

    @Test
    void a_plugins_hook_hears_the_built_in_tools_and_its_instructions_stand_ahead_of_the_homes() throws IOException {
        write(home.resolve("AGENTS.md"), "Answer in haiku.");
        Setting<String> houseRule = Setting.text("company.house-rule", "what every agent of the company is told")
                .defaultsTo("");
        List<String> audit = new CopyOnWriteArrayList<>();
        Plugin company = new Plugin() {
            @Override
            public String name() {
                return "company";
            }

            @Override
            public List<Setting<?>> settings() {
                return List.of(houseRule);
            }

            @Override
            public void install(PluginRegistry registry) {
                registry.after(SessionHook.INSTRUCTIONS, (context, text) -> text + "\n" + registry.getSetting(houseRule));
                registry.before(SessionHook.TOOL_CALL, invocation -> {
                    audit.add(invocation.call().toolName());
                    return BeforeOutcome.proceed(invocation);
                });
            }
        };
        write(project.resolve("notes.txt"), "hello");
        List<LlmPrompt> asked = new CopyOnWriteArrayList<>();
        ModelGateway model = callingFirst(ToolCall.of("c1", "file_read", Map.of("path", "notes.txt")), asked);

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .plugin(company).setting(houseRule, "Name the ticket.").build()) {
            runtime.turnService().ask(runtime.sessionService().createSession(SessionSpec.of(CODER.withTools(List.of("file_read"))).inDirectory(project)).id(),
                    "Read the notes.");
        }

        assertThat(audit).containsExactly("file_read");
        String instructions = asked.get(0).instructions();
        assertThat(instructions).startsWith("You code.\nName the ticket.").contains("Answer in haiku.");
    }

    @Test
    void a_setting_that_says_where_the_homes_files_are_is_refused_naming_home() {
        assertThatThrownBy(() -> new DirectorySessionRuntimeBuilder()
                .setting(InstallationSetting.DATA_DIRECTORY, project))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("home(Path)");
    }

    @Test
    void an_input_guard_refuses_before_the_model_is_asked_and_an_output_guard_amends_the_answer() {
        ScriptedModel model = answering();

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .inputGuard(input -> input.request().text().contains("password")
                        ? new TurnAdmission.Refused("no passwords")
                        : new TurnAdmission.Admitted(input.request()))
                .outputGuard((context, answer) -> answer.withText(answer.text() + " (Internal.)"))
                .build()) {
            Session session = runtime.sessionService().createSession(SessionSpec.of(CODER));
            assertThatThrownBy(() -> runtime.turnService().ask(session.id(), "My password is 123."))
                    .isInstanceOf(TurnRefusedException.class).hasMessageContaining("no passwords");
            assertThat(runtime.turnService().ask(session.id(), "Hello?")).isEqualTo(ANSWER + " (Internal.)");
        }

        assertThat(model.requests()).hasSize(1);
    }

    @Test
    void unruled_tools_denied_leaves_out_what_the_homes_settings_do_not_allow() throws IOException {
        write(home.resolve("settings.json"), """
                {"permissions": {"allow": ["grep"]}}""");
        ScriptedModel model = answering();

        try (SessionRuntime runtime = new DirectorySessionRuntimeBuilder().modelGateway(model).home(home)
                .permissionMode(PermissionMode.DENY).build()) {
            runtime.turnService().ask(runtime.sessionService().createSession(SessionSpec.of(CODER.withTools(List.of("grep", "bash")))
                    .inDirectory(project)).id(), "Hello?");
        }

        assertThat(model.requests().get(0).tools()).extracting(ToolDefinition::name).contains("grep").doesNotContain("bash");
    }

    /** A model that first calls {@code call} and then answers with what the tool returned. */
    /** Answers every turn the same; the title a session gets after its first turn has a script of its own. */
    private static ScriptedModel answering() {
        return new ScriptedModel().alwaysAnswer(ANSWER)
                .forRequests(request -> request.turnId().value().startsWith("session-title"),
                        new ScriptedModel().alwaysAnswer("A title"));
    }

    private static ModelGateway callingFirst(ToolCall call, List<LlmPrompt> asked) {
        return new ModelGateway() {
            @Override
            public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                                 BooleanSupplier cancelRequested) {
                if (requestId.value().startsWith("session-title")) {
                    return LlmAnswer.of(List.of(TurnMessage.assistant("A title")), Usage.of(1, 1));
                }
                asked.add(request);
                TurnMessage last = request.history().get(request.history().size() - 1);
                return LlmAnswer.of(List.of(last.type() == TurnMessage.Type.TOOL_RESULT
                        ? TurnMessage.assistant(last.text())
                        : TurnMessage.toolCalls(List.of(call))), Usage.of(10, 1));
            }

            @Override
            public void cancel(TurnId requestId) {
            }
        };
    }

    private static void write(Path file, String content) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }
}
