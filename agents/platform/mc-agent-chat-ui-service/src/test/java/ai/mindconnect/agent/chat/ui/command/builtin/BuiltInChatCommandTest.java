package ai.mindconnect.agent.chat.ui.command.builtin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ChatUiFixture;
import ai.mindconnect.agent.chat.ui.component.ChatSettingsComponent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.route.ChatSessionRoutes;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.directory.DirectoryPlugin;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;

/**
 * Chat UI tests: on a real runtime each command of the chat's own, typed into the composer, does what its button or
 * dialog does and asks the model nothing.
 */
@Timeout(60)
class BuiltInChatCommandTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final AgentDefinition OPERATOR = AgentDefinition.of("operator", "any")
            .withDescription("Runs commands.")
            .withInstructions("You operate.")
            .withMaxRounds(5);

    @TempDir
    Path allowedRoot;
    @TempDir
    Path outsideTheRoot;
    @TempDir
    Path data;

    private final List<ModelRequest> asked = new CopyOnWriteArrayList<>();
    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(ModelRequest request) {
            asked.add(request);
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(10, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    private final ObjectMapper json = new ObjectMapper();
    private LocalManagementRuntime runtime;
    private ChatUiFixture fixture;
    private SessionId chat;

    private void start(boolean directoryChoice) {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(FileStore.class, () -> mock(FileStore.class));
        registry.set(DirectoryPlugin.WORKING_DIR_ROOT, allowedRoot.toString());
        registry.set(DirectoryPlugin.CHOICE, directoryChoice);
        runtime = new ManagementRuntimeBuilder().modelGateway(model).registry(registry)
                .plugin(new SessionAttachmentPlugin()).dataDirectory(data).userHomes()
                .without(SessionTitleGeneratorPlugin.class)
                .build();
        LlmConfigService configs = mock(LlmConfigService.class);
        when(configs.getConfigs()).thenReturn(List.of(LlmConfig.of("any", StandardLlmModelProvider.OPENAI, "gpt-any")));
        fixture = new ChatUiFixture(runtime, registry, configs);
        chat = sessionManagement().createSession(SessionSpec.of(ALICE, OPERATOR)).id();
    }

    @AfterEach
    void close() {
        fixture.chatUi.close();
        runtime.close();
    }

    @Test
    void new_starts_a_chat_of_the_callers_and_goes_to_it() {
        start(true);

        UiResponse answer = typed("/new");

        List<SessionId> chats = sessionManagement().getSessions(ALICE).stream().map(ManagedSession::id).toList();
        assertThat(chats).hasSize(2).contains(chat);
        SessionId created = chats.stream().filter(id -> !id.equals(chat)).findFirst().orElseThrow();
        assertThat(answer).isEqualTo(UiResponse.navigate(ChatSessionRoutes.GET_SESSION.url(created.value())));
        assertThat(asked).isEmpty();
    }

    @Test
    void fork_as_child_branches_the_chat_off_under_it_and_goes_to_the_branch() {
        start(true);

        UiResponse answer = typed("/fork-as-child");

        assertThat(answer).isInstanceOf(UiResponse.Navigate.class);
        String branchPage = ((UiResponse.Navigate) answer).url();
        ManagedSession child = sessionManagement().getSession(
                SessionId.of(branchPage.substring(branchPage.lastIndexOf('/') + 1)));
        assertThat(child.parentId()).contains(chat);
        assertThat(branchPage).isEqualTo(ChatSessionRoutes.GET_SESSION.url(child.id().value()));
        assertThat(asked).isEmpty();
    }

    @Test
    void compress_says_what_it_summarised_and_writes_no_message() throws Exception {
        start(true);

        String answer = drawn(typed("/compress"));

        assertThat(answer).contains(CompressChatCommand.TITLE).contains("Nothing to summarise yet.");
        assertThat(sessionManagement().getMessages(chat)).isEmpty();
    }

    @Test
    void cd_with_a_path_under_the_root_makes_it_the_working_directory_and_redraws_the_composer() throws Exception {
        start(true);
        Path project = Files.createDirectory(allowedRoot.resolve("project"));

        String answer = drawn(typed("/cd " + project));

        assertThat(sessionManagement().getSession(chat).directories().workingDirectory())
                .contains(project.toRealPath());
        assertThat(answer).contains("Working directory: " + project.toRealPath()).contains("chat-form-" + chat.value())
                .doesNotContain(ChatShellComponent.DIALOG_ID);
        assertThat(asked).isEmpty();
    }

    @Test
    void cd_is_held_to_the_root_the_directory_dialog_is_held_to() {
        start(true);
        Optional<Path> before = sessionManagement().getSession(chat).directories().workingDirectory();

        assertThatThrownBy(() -> typed("/cd " + outsideTheRoot))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("must lie under");
        assertThat(sessionManagement().getSession(chat).directories().workingDirectory()).isEqualTo(before);
    }

    @Test
    void cd_without_a_path_opens_the_directory_dialog() throws Exception {
        start(true);

        assertThat(drawn(typed("/cd"))).contains(ChatShellComponent.DIALOG_ID).contains("Working directory");
    }

    @Test
    void cd_changes_and_opens_nothing_where_choosing_a_directory_is_switched_off() throws Exception {
        start(false);
        Path project = Files.createDirectory(allowedRoot.resolve("project"));
        Optional<Path> before = sessionManagement().getSession(chat).directories().workingDirectory();

        assertThat(drawn(typed("/cd"))).contains(ChangeDirectoryChatCommand.CHOICE_OFF)
                .doesNotContain(ChatShellComponent.DIALOG_ID);
        assertThat(drawn(typed("/cd " + project))).contains(ChangeDirectoryChatCommand.CHOICE_OFF);
        assertThat(sessionManagement().getSession(chat).directories().workingDirectory()).isEqualTo(before);
    }

    @Test
    void model_opens_the_settings_dialog() throws Exception {
        start(true);

        assertThat(drawn(typed("/model"))).contains(ChatShellComponent.DIALOG_ID).contains(ChatSettingsComponent.TITLE);
        assertThat(asked).isEmpty();
    }

    private UiResponse typed(String line) {
        return fixture.turn.submit(chat.value(), Map.of("message", line), ALICE);
    }

    private String drawn(UiResponse answer) throws IOException {
        return json.writeValueAsString(ChatUiFixture.body(answer));
    }

    private SessionManagement sessionManagement() {
        return runtime.in(Scope.local()).sessionManagement();
    }
}
