package ai.mindconnect.agent.chat.ui.turn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ChatUiFixture;
import ai.mindconnect.agent.chat.ui.command.ChatCommand;
import ai.mindconnect.agent.chat.ui.command.ChatCommandOffer;
import ai.mindconnect.agent.chat.ui.command.ChatCommandRequest;
import ai.mindconnect.agent.chat.ui.command.ChatInput;
import ai.mindconnect.agent.chat.ui.command.builtin.BuiltInChatCommandList;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.PermissionRule;
import ai.mindconnect.agent.loop.domain.SkillDefinition;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.loop.domain.ToolCall;
import ai.mindconnect.agent.loop.domain.ToolDefinition;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiPatch;
import ai.mindconnect.ui.model.UiToast;

/**
 * Chat UI tests: on a real runtime a line that begins with a slash is run as a command, sent on as a message that
 * names its skill, or sent as it stands — when the chat is idle and while a turn runs.
 */
@Timeout(60)
class ChatCommandLineTurnTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions("You operate.")
            .withToolBindings(List.of(ToolBinding.of("hold")))
            .withSkills("java-test")
            .withMaxRounds(5);

    @TempDir
    Path dir;

    private final Deque<TurnMessage> script = new ArrayDeque<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(ModelRequest request) {
            synchronized (script) {
                return LlmAnswer.of(List.of(script.isEmpty() ? TurnMessage.assistant("Done.") : script.pop()),
                        Usage.of(10, 1));
            }
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    private final CountDownLatch holdMayFinish = new CountDownLatch(1);
    private final CountDownLatch holdRuns = new CountDownLatch(1);
    private final ObjectMapper json = new ObjectMapper();
    private final int[] contributedCommandRuns = new int[1];
    private PluginRegistry registry;
    private LocalManagementRuntime runtime;
    private ChatUiFixture fixture;
    private SessionId chat;

    @BeforeEach
    void setUp() {
        registry = new DefaultPluginRegistry();
        registry.provide(FileStore.class, () -> mock(FileStore.class));
        registry.contribute(SessionSkillResolver.class, SessionSkillResolver.of(SkillResolver.of(
                SkillDefinition.of("java-test", "How tests are written.", "Write a main."),
                SkillDefinition.of("release", "How a release is cut.", "Tag it."))));
        registry.contribute(ChatCommand.class, new ChatCommand() {
            @Override
            public String name() {
                return "/report";
            }

            @Override
            public String description() {
                return "Write the report";
            }

            @Override
            public UiResponse run(ChatCommandRequest request) {
                contributedCommandRuns[0]++;
                return UiResponse.patch(UiPatch.of().toast(UiToast.success("Report on " + request.argument())));
            }
        });
        runtime = new ManagementRuntimeBuilder().modelGateway(model).registry(registry)
                .plugin(new SessionAttachmentPlugin()).dataDirectory(dir)
                .tool(Tool.of(new ToolDefinition("hold", "Runs until it is let go.", Map.of("type", "object")), arguments -> {
                    holdRuns.countDown();
                    try {
                        holdMayFinish.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return "hold interrupted";
                    }
                    return "hold done";
                }))
                .permissionRule(PermissionRule.allow("hold"), PermissionRule.allow("skill"))
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        fixture = new ChatUiFixture(runtime, registry, mock(LlmConfigService.class));
        chat = runtime.in(Scope.local()).sessionManagement().createSession(SessionSpec.of(ALICE, OPERATOR)).id();
    }

    @AfterEach
    void close() {
        holdMayFinish.countDown();
        fixture.chatUi.close();
        runtime.close();
    }

    @Test
    void the_message_field_offers_the_commands_and_the_skills_the_agent_of_the_chat_picked_behind_a_slash()
            throws Exception {
        String page = drawn(fixture.chatSession.getSession(chat.value(), ALICE,
                UiSession.inMemory()));

        assertThat(page).contains("\"suggestTrigger\":\"/\"")
                .contains("/compress").contains("/report").contains("/java-test");
        assertThat(new BuiltInChatCommandList().catalogWith(() -> registry.all(ChatCommand.class), runtime)
                .offeredFor(opened())).extracting(ChatCommandOffer::value).containsExactly("/report", "/java-test");
    }

    @Test
    void a_skill_line_is_sent_as_a_message_that_keeps_the_typed_line_and_names_the_skill_to_load() {
        UiResponse answer = typed("/Java-Test write one for Foo");
        awaitIdle();

        assertThat(answer).isEqualTo(UiResponse.patch(UiPatch.of()));
        assertThat(userMessages()).containsExactly(
                new ChatInput.Skill("java-test", "/Java-Test write one for Foo").message());
    }

    @Test
    void a_skill_the_agent_did_not_pick_and_any_other_slash_text_are_sent_as_typed() {
        typed("/release now");
        awaitIdle();
        typed("/etc/hosts is broken");
        awaitIdle();

        assertThat(userMessages()).containsExactly("/release now", "/etc/hosts is broken");
    }

    @Test
    void a_contributed_command_is_run_with_its_argument_and_nothing_is_sent() throws Exception {
        String answer = drawn(typed("/report the third quarter"));

        assertThat(answer).contains("Report on the third quarter");
        assertThat(contributedCommandRuns[0]).isEqualTo(1);
        assertThat(userMessages()).isEmpty();
    }

    @Test
    void while_a_turn_runs_a_command_is_answered_with_a_note_and_not_run_whether_said_into_the_turn_or_queued()
            throws Exception {
        holdATurn();

        String steered = drawn(fixture.runningTurn.steer(chat.value(), Map.of("message", "/report now"), ALICE));
        String queued = drawn(fixture.runningTurn.queue(chat.value(), Map.of("message", "/compress"), ALICE));

        assertThat(steered).contains("/report is available once the turn has ended.");
        assertThat(queued).contains("/compress is available once the turn has ended.");
        assertThat(contributedCommandRuns[0]).isZero();
        assertThat(opened().getWaitingMessages()).isEmpty();
        holdMayFinish.countDown();
        awaitIdle();
        assertThat(userMessages()).containsExactly("Hold it.");
    }

    @Test
    void while_a_turn_runs_a_skill_line_is_rewritten_whether_said_into_the_turn_or_queued() throws Exception {
        holdATurn();

        fixture.runningTurn.queue(chat.value(), Map.of("message", "/java-test queued"), ALICE);
        fixture.runningTurn.steer(chat.value(), Map.of("message", "/java-test steered"), ALICE);
        fixture.runningTurn.queue(chat.value(), Map.of("message", "/tmp/queued as typed"), ALICE);
        holdMayFinish.countDown();
        awaitIdle();

        assertThat(userMessages()).containsExactlyInAnyOrder("Hold it.",
                new ChatInput.Skill("java-test", "/java-test queued").message(),
                new ChatInput.Skill("java-test", "/java-test steered").message(),
                "/tmp/queued as typed");
    }

    private void holdATurn() throws InterruptedException {
        script.add(TurnMessage.toolCalls(List.of(ToolCall.of("h1", "hold", Map.of()))));
        typed("Hold it.");
        assertThat(holdRuns.await(10, TimeUnit.SECONDS)).isTrue();
    }

    private UiResponse typed(String line) {
        return fixture.turn.submit(chat.value(), Map.of("message", line), ALICE);
    }

    private ManagedSessionHandle opened() {
        return runtime.in(Scope.local()).openExistingSession(chat).orElseThrow();
    }

    private void awaitIdle() {
        assertThat(opened().awaitIdle(Duration.ofSeconds(20))).isEqualTo(SessionStatus.IDLE);
    }

    private List<String> userMessages() {
        return opened().getMessages().stream()
                .filter(message -> message.type() == TurnMessage.Type.USER)
                .map(message -> message.content().stream()
                        .filter(ContentPart.Text.class::isInstance).map(part -> ((ContentPart.Text) part).text())
                        .reduce("", String::concat))
                .toList();
    }

    private String drawn(UiResponse answer) throws IOException {
        return json.writeValueAsString(ChatUiFixture.body(answer));
    }
}
