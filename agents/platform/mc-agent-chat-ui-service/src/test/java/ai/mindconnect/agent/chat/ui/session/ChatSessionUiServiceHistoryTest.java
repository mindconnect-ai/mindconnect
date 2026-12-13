package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ChatUiFixture;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.jackson.IdJsonModule;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.LlmAnswer;
import ai.mindconnect.agent.loop.domain.LlmPrompt;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.Usage;
import ai.mindconnect.agent.loop.port.out.ModelGateway;
import ai.mindconnect.agent.loop.port.out.TurnEventListener;
import ai.mindconnect.agent.management.builder.ManagementRuntimeBuilder;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;
import ai.mindconnect.ui.endpoint.UiSession;
import ai.mindconnect.ui.model.UiTrigger;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * A screen that embeds the chat draws it with its own history drawer: its title, its "new" trigger, its
 * row links, and its own conversations; a chat that is not the caller's stays refused all the same.
 */
@Timeout(30)
class ChatSessionUiServiceHistoryTest {

    private static final UserId ALICE = UserId.of("alice");
    private static final UserId BOB = UserId.of("bob");
    private static final String BUILDER = "builder";
    private static final ChatShellComponent.History BUILDER_HISTORY = new ChatShellComponent.History(
            "Agent Builder", "New conversation", UiTrigger.api("POST", "/admin/builder/agents/start"),
            id -> "/admin/builder/agents?session=" + id.value());

    @TempDir
    Path dir;

    private final ModelGateway model = new ModelGateway() {
        @Override
        public LlmAnswer ask(TurnId requestId, SessionId sessionId, LlmPrompt request, TurnEventListener events,
                             BooleanSupplier cancelRequested) {
            return LlmAnswer.of(List.of(TurnMessage.assistant("Done.")), Usage.of(1, 1));
        }

        @Override
        public void cancel(TurnId requestId) {
        }
    };
    private ManagementRuntime runtime;
    private SessionManagement sessionManagement;
    private ManagedAgent builderAgent;
    private ChatUiFixture fixture;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        runtime = new ManagementRuntimeBuilder().modelGateway(model).registry(registry)
                .dataDirectory(dir).without(SessionTitleGeneratorPlugin.class).build();
        sessionManagement = runtime.in(Scope.local()).sessionManagement();
        builderAgent = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                AgentDefinition.of("agent-builder", "cheap").withDescription("Builds.").withInstructions("You build.")));
        LlmConfigService configs = mock(LlmConfigService.class);
        when(configs.getConfigs()).thenReturn(List.of(LlmConfig.of("cheap", StandardLlmModelProvider.OPENAI, "gpt-cheap")));
        fixture = new ChatUiFixture(registry, new SessionTurnService(registry), new SessionStarter(registry),
                sessionManagement, new JsonMapperFactory(List.of(new IdJsonModule())).create(),
                new ChatStreamBusRegistry(), configs);
    }

    @AfterEach
    void close() {
        runtime.close();
    }

    private static String json(UiResponse response) throws Exception {
        return new ObjectMapper().writeValueAsString(ChatUiFixture.body(response));
    }

    private SessionId startedBuilderConversation() {
        var started = fixture.chatSession.startSession(builderAgent.id(), ALICE, BUILDER, BUILDER_HISTORY,
                UiSession.inMemory());
        assertThat(started).isInstanceOf(UiResponse.Page.class);
        return sessionManagement.getSessions(ALICE).stream()
                .filter(session -> BUILDER.equals(session.type())).findFirst().orElseThrow().id();
    }

    @Test
    void a_started_conversation_shows_the_embedding_screens_drawer() throws Exception {
        var started = fixture.chatSession.startSession(builderAgent.id(), ALICE, BUILDER, BUILDER_HISTORY,
                UiSession.inMemory());

        SessionId conversation = sessionManagement.getSessions(ALICE).get(0).id();
        assertThat(json(started))
                .contains("\"title\":\"Agent Builder\"", "\"label\":\"New conversation\"", "/admin/builder/agents/start",
                        "/admin/builder/agents?session=" + conversation.value())
                .doesNotContain("\"title\":\"Chats\"", "\"/chat/sessions\"");
    }

    @Test
    void an_opened_conversation_lists_only_the_screens_own_conversations() throws Exception {
        SessionId conversation = startedBuilderConversation();
        SessionId chat = sessionManagement.createSession(SessionSpec.of(ALICE, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();

        String page = json(fixture.chatSession.getSession(conversation.value(), ALICE, BUILDER_HISTORY,
                UiSession.inMemory()));

        assertThat(page).contains("\"title\":\"Agent Builder\"", "/admin/builder/agents?session=" + conversation.value())
                .doesNotContain(chat.value());
    }

    @Test
    void the_chats_own_route_keeps_the_chats_drawer() throws Exception {
        SessionId chat = sessionManagement.createSession(SessionSpec.of(ALICE, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();

        assertThat(json(fixture.chatSession.getSession(chat.value(), ALICE, UiSession.inMemory())))
                .contains("\"title\":\"Chats\"", "\"/chat/sessions\"", "\"label\":\"New chat\"",
                        "/chat/sessions/" + chat.value())
                .doesNotContain("Agent Builder");
    }

    @Test
    void someone_elses_or_an_unknown_conversation_is_refused_with_its_own_drawer_too() {
        SessionId conversation = startedBuilderConversation();

        assertThat(fixture.chatSession.getSession(conversation.value(), BOB, BUILDER_HISTORY, UiSession.inMemory()))
                .isInstanceOf(UiResponse.NotFound.class);
        assertThat(fixture.chatSession.getSession(SessionId.random().value(), ALICE, BUILDER_HISTORY,
                UiSession.inMemory())).isInstanceOf(UiResponse.NotFound.class);
        assertThat(sessionManagement.getSessions(ALICE)).extracting(ManagedSession::type).containsExactly(BUILDER);
    }
}
