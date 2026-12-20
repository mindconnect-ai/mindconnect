package ai.mindconnect.agent.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.cli.agentclient.AgentClient;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.plugin.LlmConfigPlugin;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.schema.Schema;
import ai.mindconnect.agent.scope.Scope;

/** The prompt, typed at and read as a person does, over a runtime with a model the test speaks for. */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class CliRunnerTest {

    /** Answers from its script, then "Done."; keeps what the user said last each time it was asked. */
    private static final class ScriptedModel implements ModelGateway {
        private final Deque<TurnMessage> script = new ArrayDeque<>();
        private final List<String> lastSaid = new CopyOnWriteArrayList<>();
        private final List<String> modelsAsked = new CopyOnWriteArrayList<>();

        @Override
        public synchronized LlmAnswer ask(ModelRequest request) {
            lastSaid.add(request.prompt().history().getLast().text());
            modelsAsked.add(request.prompt().modelSettings().model());
            return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    }

    private static final TurnMessage ASKS = TurnMessage.toolCalls(
            List.of(ToolCall.of("q1", "ask_user", Map.of("question", "Which city?"))));

    @TempDir
    Path data;

    private final ScriptedModel model = new ScriptedModel();

    /** What the CLI printed while these lines were typed in a new session of the one agent, and then {@code /quit}. */
    private String typed(String... lines) {
        Tool deploy = Tool.needingApproval(Tool.of("deploy", "Deploys.",
                Schema.object().prop("target", Schema.string()), arguments -> "deployed"));
        AgentDefinition agent = AgentDefinition.of("planner", "any")
                .withDescription("Plans.")
                .withInstructions("You plan.")
                .withToolBindings(ToolBinding.of("ask_user"), ToolBinding.of("deploy").withFixedParameter("target", "production"));
        PluginRegistry registry = new DefaultPluginRegistry();
        InputStream in = System.in;
        PrintStream out = System.out;
        ByteArrayOutputStream printed = new ByteArrayOutputStream();
        try (LocalManagementRuntime runtime = new ManagementRuntimeBuilder().registry(registry).modelGateway(model)
                .dataDirectory(data).tool(deploy).plugin(new LlmConfigPlugin())
                .without(SessionTitleGeneratorPlugin.class).build()) {
            runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(agent));
            runtime.in(Scope.local()).get(LlmConfigService.class).save(LlmConfig.alias("fast", "any"));
            System.setIn(new ByteArrayInputStream(("1\n" + String.join("\n", lines) + "\n/quit\n")
                    .getBytes(StandardCharsets.UTF_8)));
            System.setOut(new PrintStream(printed, true, StandardCharsets.UTF_8));
            new CliRunner(new AgentClient(registry), mock(InitialDataLoader.class),
                    new SlashCommandCatalog(List.of(new ModelCommand(registry)),
                            new PromptFileReader(data.resolve("commands"))),
                    new CliStateStore(new ObjectMapper(), data.toString()), "ada", new ObjectMapper(), data.toString()).run();
        } finally {
            System.setIn(in);
            System.setOut(out);
        }
        return printed.toString(StandardCharsets.UTF_8);
    }

    @Test
    void an_approval_shows_the_arguments_the_tool_runs_with_the_bindings_fixed_ones_in() {
        model.script.add(TurnMessage.toolCalls(List.of(ToolCall.of("d1", "deploy", Map.of()))));

        assertThat(typed("Ship it.", "n")).contains("approval required: tool 'deploy' {target=production}");
    }

    @Test
    void a_sentence_typed_at_an_approval_denies_the_call_and_reaches_the_model_after_the_denial() {
        model.script.add(TurnMessage.toolCalls(List.of(ToolCall.of("d1", "deploy", Map.of()))));

        assertThat(typed("Ship it.", "Deploy to staging instead.")).contains("denied; said to the agent");

        assertThat(model.lastSaid).containsExactly("Ship it.", "Deploy to staging instead.");
    }

    @Test
    void a_prompt_file_of_the_home_is_sent_by_its_name_with_what_is_typed_after_it() throws IOException {
        Files.createDirectories(data.resolve("commands"));
        Files.writeString(data.resolve("commands/review.md"), "Review $ARGUMENTS for bugs.\n");

        typed("/review the parser");

        assertThat(model.lastSaid).containsExactly("Review the parser for bugs.");
    }

    @Test
    void model_lists_the_llm_configs_and_switches_this_session_to_one_from_its_next_turn_on() {
        String printed = typed("Hello.", "/model", "/model slow", "/model fast", "Again.");

        assertThat(printed).contains("    fast").contains("[No LLM config named 'slow'.")
                .contains("[This session talks to fast from its next turn on;");
        assertThat(model.modelsAsked).containsExactly("any", "fast");
    }

    @Test
    void the_answer_of_a_model_that_does_not_stream_is_printed() {
        model.script.add(TurnMessage.assistant("Bremen it is."));

        assertThat(typed("Where to?")).contains("Bremen it is.");
    }

    @Test
    void a_turn_the_model_ends_without_text_is_not_left_looking_unanswered() {
        model.script.add(TurnMessage.assistant(""));

        assertThat(typed("Hello.")).contains("[The agent ended the turn without saying anything.]");
    }

    @Test
    void a_command_the_runtime_refuses_says_why_and_the_prompt_goes_on() {
        model.script.add(ASKS);

        assertThat(typed("Plan a trip.", "", "/delete-message 1-last")).contains("[Failed: ").endsWith("Goodbye!\n");
    }

    @Test
    void a_message_typed_while_a_question_is_open_is_not_sent_when_the_question_is_left_open_again() {
        model.script.add(ASKS);

        String printed = typed("Plan a trip.", "", "And the weather?", "", "/cancel", "Another trip.");

        assertThat(printed.split("your answer, then enter", -1)).as("asked twice").hasSize(3);
        assertThat(printed).contains("[Not sent: ").endsWith("Goodbye!\n");
        assertThat(model.lastSaid).containsExactly("Plan a trip.", "Another trip.");
    }

    @Test
    void a_message_typed_while_a_question_is_open_is_sent_once_the_question_is_answered() {
        model.script.add(ASKS);

        assertThat(typed("Plan a trip.", "", "And the weather?", "Bremen")).doesNotContain("[Not sent: ");

        assertThat(model.lastSaid).containsExactly("Plan a trip.", "Bremen", "And the weather?");
    }
}
