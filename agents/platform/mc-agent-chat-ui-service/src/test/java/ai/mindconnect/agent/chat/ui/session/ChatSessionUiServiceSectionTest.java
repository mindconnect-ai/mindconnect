package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ChatUiFixture;
import ai.mindconnect.agent.chat.ui.component.ChatSection;
import ai.mindconnect.agent.chat.ui.component.ChatSectionComponent;
import ai.mindconnect.agent.chat.ui.component.ChatSectionRenameComponent;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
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
import ai.mindconnect.ui.endpoint.UiSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A person files their own chat under a section, a new one or one that exists, and takes it out again. */
@Timeout(30)
class ChatSessionUiServiceSectionTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");

    @TempDir
    Path dir;

    private LocalManagementRuntime runtime;
    private SessionManagement sessionManagement;
    private ChatUiFixture fixture;
    private SessionId chat;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(FileStore.class, () -> mock(FileStore.class));
        runtime = new ManagementRuntimeBuilder().modelGateway(mock(ModelGateway.class)).registry(registry)
                .plugin(new SessionAttachmentPlugin())
                .dataDirectory(dir).without(SessionTitleGeneratorPlugin.class).build();
        sessionManagement = runtime.in(Scope.local()).sessionManagement();
        LlmConfigService configs = mock(LlmConfigService.class);
        when(configs.getConfigs()).thenReturn(List.of(LlmConfig.of("cheap", StandardLlmModelProvider.OPENAI, "gpt-cheap")));
        fixture = new ChatUiFixture(runtime, registry, configs);
        chat = sessionManagement.createSession(SessionSpec.of(ALICE, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();
    }

    @AfterEach
    void close() {
        fixture.chatUi.close();
        runtime.close();
    }

    private UiResponse move(UserId user, String picked, String named) {
        return fixture.chatSession.moveToSection(chat.value(),
                Map.of(ChatSectionComponent.SECTION, picked, ChatSectionComponent.NEW_SECTION, named), user,
                UiSession.inMemory());
    }

    private java.util.Optional<String> section() {
        return ChatSection.of(sessionManagement.getSession(chat));
    }

    @Test
    void a_new_name_files_the_chat_and_wins_over_the_pick() {
        assertThat(move(ALICE, "Home", " Work ")).isInstanceOf(UiResponse.Page.class);

        assertThat(section()).contains("Work");
    }

    @Test
    void picking_no_section_takes_the_chat_back_among_the_recent_ones() {
        move(ALICE, "Work", "");
        assertThat(section()).contains("Work");

        move(ALICE, "", "");

        assertThat(section()).isEmpty();
    }

    private static String idOf(String section) {
        return ChatSectionRenameComponent.form(section).getId().substring("chat-section-rename-".length());
    }

    @Test
    void renaming_a_section_moves_every_chat_in_it_and_leaves_the_others() {
        SessionId second = sessionManagement.createSession(SessionSpec.of(ALICE, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();
        SessionId elsewhere = sessionManagement.createSession(SessionSpec.of(ALICE, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();
        move(ALICE, "", "Work");
        fixture.chatSession.moveToSection(second.value(), Map.of(ChatSectionComponent.SECTION, "work"), ALICE,
                UiSession.inMemory());
        fixture.chatSession.moveToSection(elsewhere.value(), Map.of(ChatSectionComponent.SECTION, "Home"), ALICE,
                UiSession.inMemory());

        assertThat(fixture.chatSession.renameSection(idOf("Work"), Map.of(ChatSectionRenameComponent.NAME, "Office"),
                ALICE, UiSession.inMemory())).isInstanceOf(UiResponse.Page.class);

        assertThat(section()).contains("Office");
        assertThat(ChatSection.of(sessionManagement.getSession(second))).contains("Office");
        assertThat(ChatSection.of(sessionManagement.getSession(elsewhere))).contains("Home");
    }

    @Test
    void a_section_keeps_its_name_when_none_is_given_and_nobody_renames_anothers() {
        move(ALICE, "", "Work");

        fixture.chatSession.renameSection(idOf("Work"), Map.of(ChatSectionRenameComponent.NAME, " "), ALICE,
                UiSession.inMemory());
        assertThat(fixture.chatSession.renameSection(idOf("Work"), Map.of(ChatSectionRenameComponent.NAME, "Mine"),
                BOB, UiSession.inMemory())).isInstanceOf(UiResponse.NotFound.class);
        assertThat(fixture.chatSession.renameSectionDialog(idOf("Work"), BOB)).isInstanceOf(UiResponse.NotFound.class);

        assertThat(section()).contains("Work");
    }

    @Test
    void someone_elses_chat_is_not_filed() {
        assertThat(move(BOB, "", "Mine")).isInstanceOf(UiResponse.NotFound.class);
        assertThat(fixture.chatSession.sectionDialog(chat.value(), BOB)).isInstanceOf(UiResponse.NotFound.class);

        assertThat(section()).isEmpty();
    }
}
