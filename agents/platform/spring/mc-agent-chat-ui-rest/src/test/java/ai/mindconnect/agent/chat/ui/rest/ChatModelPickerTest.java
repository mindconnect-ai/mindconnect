package ai.mindconnect.agent.chat.ui.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

import ai.mindconnect.agent.api.rest.service.ChatOpening;
import ai.mindconnect.agent.api.rest.service.SessionFileService;
import ai.mindconnect.agent.chat.ui.ChatHostLinks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.access.domain.AccessAction;
import ai.mindconnect.agent.access.domain.AccessResource;
import ai.mindconnect.agent.access.port.in.AccessGuard;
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
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.title.SessionTitleGeneratorPlugin;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.api.rest.service.SessionTurns;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.llm.management.domain.LlmConfig;
import ai.mindconnect.llm.management.domain.StandardLlmModelProvider;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.DefaultPluginRegistry;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The chat's model picker lists the LLM configs the user may use, and the one the chat runs on, which a
 * stored agent may bring; a new chat on the fallback agent starts on a model the user may use.
 */
@Timeout(30)
class ChatModelPickerTest {

    private static final UserId ALICE = UserId.of("alice");
    /** The model nobody may pick, the default pointer included. */
    private static final String PREMIUM = "agent-default";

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
    private final AccessGuard guard = new AccessGuard() {
        @Override
        public boolean allows(AccessAction action, AccessResource what) {
            return !(what instanceof AccessResource.LlmConfig config && config.name().equals(PREMIUM));
        }

        @Override
        public boolean allows(UserId user, AccessAction action, AccessResource what) {
            return allows(action, what);
        }

        @Override
        public void require(AccessAction action, AccessResource what) {
            if (!allows(action, what)) {
                throw new IllegalStateException("refused " + what);
            }
        }
    };
    private ManagementRuntime runtime;
    private SessionManagement sessionManagement;
    private ChatUiController controller;

    @BeforeEach
    void setUp() {
        PluginRegistry registry = new DefaultPluginRegistry();
        registry.provide(AccessGuard.class, () -> guard);
        runtime = new ManagementRuntimeBuilder().modelGateway(model).registry(registry)
                .dataDirectory(dir).without(SessionTitleGeneratorPlugin.class).build();
        sessionManagement = runtime.in(Scope.local()).sessionManagement();
        LlmConfigService configs = mock(LlmConfigService.class);
        when(configs.getConfigs()).thenReturn(List.of(config(PREMIUM), config("cheap"), config("fast")));
        var beans = new StaticListableBeanFactory();
        controller = new ChatUiController(
                ai.mindconnect.agent.management.directory.WorkingDirPolicy.unrestricted(),
                new SessionTurns(registry), registry, mock(ChatOpening.class),
                sessionManagement, mock(ai.mindconnect.agent.tools.todo.TodoListService.class),
                new JsonMapperFactory(List.of(new IdJsonModule())).create(),
                mock(ai.mindconnect.agent.plugin.llmtrace.port.out.LlmCallTraceRepository.class),
                new ActiveStreams(), new SessionStreams(),
                mock(SessionFileService.class),
                beans.getBeanProvider(ChatHostLinks.class), configs,
                mock(ai.mindconnect.agent.tool.port.out.ToolRegistry.class),
                beans.getBeanProvider(ai.mindconnect.agent.management.directory.WorkingDirBrowser.class));
    }

    @AfterEach
    void close() {
        runtime.close();
    }

    private static LlmConfig config(String name) {
        return LlmConfig.of(name, StandardLlmModelProvider.OPENAI, "gpt-" + name);
    }

    private String picker(SessionId chat) throws Exception {
        return new ObjectMapper().writeValueAsString(controller.settingsDialog(chat.value(), ALICE).getBody());
    }

    @Test
    void the_picker_lists_only_the_models_the_user_may_use() throws Exception {
        SessionId chat = sessionManagement.createSession(SessionSpec.of(ALICE, AgentDefinition.of("helper", "cheap")
                .withDescription("Helps.").withInstructions("You help."))).id();

        assertThat(picker(chat)).contains("\"value\":\"cheap\"", "\"value\":\"fast\"")
                .doesNotContain("\"value\":\"" + PREMIUM + "\"");
    }

    @Test
    void a_stored_agents_own_model_is_listed_as_the_one_the_chat_runs_on() throws Exception {
        ManagedAgent deep = runtime.in(Scope.local()).agentManagement().create(ManagedAgent.of(
                AgentDefinition.of("deep", PREMIUM).withDescription("Thinks.").withInstructions("You think.")));
        SessionId chat = sessionManagement.createSession(SessionSpec.of(ALICE, deep.definition())).id();

        assertThat(picker(chat)).contains("\"value\":\"" + PREMIUM + "\"", "\"value\":\"cheap\"");
    }

    @Test
    void a_new_chat_on_the_fallback_agent_starts_on_the_first_model_the_user_may_use() {
        controller.createSession(ALICE);

        assertThat(sessionManagement.getSessions(ALICE)).singleElement().satisfies(chat ->
                assertThat(sessionManagement.findAgent(chat.id()).orElseThrow().modelSettings().model())
                        .isEqualTo("cheap"));
    }
}
