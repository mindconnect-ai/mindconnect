package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.ui.shared.LiveSubscription;
import ai.mindconnect.agent.ui.shared.MenuContribution;
import ai.mindconnect.agent.ui.shared.MenuRequest;
import ai.mindconnect.ui.model.UiMenuItem;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import ai.mindconnect.agent.loop.port.out.ModelRequest;
import ai.mindconnect.agent.management.attachment.SessionAttachmentPlugin;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.chat.ChatUiFixture;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.port.in.LocalManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.filestore.port.out.FileStore;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The chats in a host's menu come from the sessions alone: which of them is new is told by the mark the chat keeps
 * at a session once it had it on screen, and a change of the user's sessions is all the contribution reports.
 */
@Timeout(30)
class ChatMenuContributionTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final MenuRequest AS_ALICE = new MenuRequest(Optional.of(ALICE), false);

    @TempDir
    Path dir;

    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(ModelRequest request) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    private LocalManagementRuntime runtime;
    private SessionManagement sessionManagement;
    private ChatUiFixture fixture;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(FileStore.class, () -> mock(FileStore.class));
        runtime = new ManagementRuntimeBuilder().modelGateway(model).registry(registry)
                .plugin(new SessionAttachmentPlugin())
                .dataDirectory(dir).without(SessionTitleGeneratorPlugin.class).build();
        sessionManagement = runtime.in(Scope.local()).sessionManagement();
        LlmConfigService configs = mock(LlmConfigService.class);
        when(configs.getConfigs()).thenReturn(List.of(LlmConfig.of("cheap", StandardLlmModelProvider.OPENAI, "gpt-cheap")));
        fixture = new ChatUiFixture(runtime, registry, configs);
    }

    @AfterEach
    void close() {
        fixture.chatUi.close();
        runtime.close();
    }

    private SessionId startedElsewhere(UserId user) {
        return sessionManagement.createSession(SessionSpec.of(user, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();
    }

    private MenuContribution contribution() {
        return fixture.chatSession.menuContribution();
    }

    private List<UiMenuItem> rows() {
        return contribution().items(AS_ALICE).get(0).getChildren();
    }

    private UiMenuItem row(SessionId chat) {
        return rows().stream().filter(row -> ("chat-" + chat.value()).equals(row.getId())).findFirst().orElseThrow();
    }

    @Test
    void the_contribution_is_the_chat_group_with_the_new_chat_and_the_users_own_chats() {
        SessionId mine = startedElsewhere(ALICE);
        SessionId theirs = startedElsewhere(BOB);

        List<UiMenuItem> items = contribution().items(AS_ALICE);

        assertThat(contribution().id()).isEqualTo("nav-chat");
        assertThat(items).singleElement().satisfies(group -> {
            assertThat(group.getId()).isEqualTo("nav-chat");
            assertThat(group.getLabel()).isEqualTo("Chat");
        });
        assertThat(rows()).extracting(UiMenuItem::getId).containsExactly("chat-new", "chat-" + mine.value())
                .doesNotContain("chat-" + theirs.value());
        assertThat(contribution().items(new MenuRequest(Optional.empty(), false))).as("nobody signed in").isEmpty();
    }

    @Test
    void a_chat_started_elsewhere_is_new_until_the_chat_had_it_on_screen() {
        SessionId chat = startedElsewhere(ALICE);
        assertThat(row(chat).getBadge()).isEqualTo("new");
        assertThat(sessionManagement.getSession(chat).metadata()).doesNotContainKey(ChatMark.SHOWN_AT);

        fixture.chatSession.getSession(chat.value(), ALICE, UiSession.inMemory());

        Object shownAt = sessionManagement.getSession(chat).metadata().get(ChatMark.SHOWN_AT);
        assertThat(shownAt).isInstanceOf(String.class);
        assertThat(row(chat).getBadge()).as("in any browser: the mark is the session's").isNotEqualTo("new");

        fixture.chatSession.getSession(chat.value(), ALICE, UiSession.inMemory());
        assertThat(sessionManagement.getSession(chat).metadata().get(ChatMark.SHOWN_AT))
                .as("when it was first shown stays").isEqualTo(shownAt);
    }

    @Test
    void a_change_of_the_users_sessions_is_reported_and_showing_a_chat_is_none() {
        AtomicInteger changes = new AtomicInteger();
        SessionId chat;
        try (LiveSubscription watching = contribution().watch(AS_ALICE, changes::incrementAndGet)) {
            chat = startedElsewhere(ALICE);
            assertThat(changes).as("opened").hasValue(1);
            startedElsewhere(BOB);
            assertThat(changes).as("another user's session is none of hers").hasValue(1);

            fixture.chatSession.getSession(chat.value(), ALICE, UiSession.inMemory());
            assertThat(sessionManagement.getSession(chat).metadata()).containsKey(ChatMark.SHOWN_AT);
            assertThat(changes).as("the mark of a shown chat redraws no menu").hasValue(1);

            sessionManagement.rename(chat, "Quarterly numbers");
            assertThat(changes).as("renamed").hasValue(2);
            assertThat(row(chat).getLabel()).isEqualTo("Quarterly numbers");

            sessionManagement.delete(chat);
            assertThat(changes).as("deleted").hasValue(3);
        }
        startedElsewhere(ALICE);
        assertThat(changes).as("no longer watched").hasValue(3);
    }

    @Test
    void the_branches_of_a_chat_are_listed_once_one_of_them_was_on_screen() {
        SessionId chat = startedElsewhere(ALICE);
        fixture.chatSession.getSession(chat.value(), ALICE, UiSession.inMemory());
        assertThat(ChatMark.isBranched(sessionManagement.getSession(chat))).isFalse();

        fixture.chatSession.forkAsChild(chat.value(), ALICE, UiSession.inMemory());

        SessionId branch = sessionManagement.getChildSessions(chat).get(0).id();
        assertThat(ChatMark.isBranched(sessionManagement.getSession(chat))).isTrue();
        assertThat(rows()).extracting(UiMenuItem::getId)
                .containsExactly("chat-new", "chat-" + chat.value(), "chat-" + branch.value());
    }
}
