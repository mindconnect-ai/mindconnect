package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.ChatToolCatalog;
import ai.mindconnect.agent.chat.ui.session.ChatAgentCopyEditor;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSessionLifecycle;
import ai.mindconnect.agent.chat.ui.session.ChatShellPage;
import ai.mindconnect.agent.chat.ui.session.DefaultChat;
import ai.mindconnect.agent.chat.ui.tool.ChatToolDialog;
import ai.mindconnect.agent.chat.ui.tool.SubAgentTest;
import ai.mindconnect.agent.chat.ui.turn.ChatStreamPublisher;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.api.service.SessionStarter;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.management.directory.WorkingDirPolicy;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.agent.ui.shared.ChatConnectionSource;
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.agent.ui.shared.ConnectionChipComponent;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.common.env.EnvVarResolver;
import ai.mindconnect.llm.management.port.in.LlmConfigService;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiResponse;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.Mockito.mock;

/** Chat UI tests: the chat's UI services and their parts, wired as the auto-configuration wires them. */
public final class ChatUiFixture {

    public final ChatSessionUiService chatSession;
    public final ChatSettingsUiService chatSettings;
    public final TurnUiService turn;
    public final RunningTurnUiService runningTurn;
    public final ChatTurnControl turnControl;
    public final SessionOwnership ownership;

    public ChatUiFixture(PluginRegistry registry, SessionTurnService sessionTurnService, SessionStarter sessionStarter,
                  SessionManagement sessionManagement, ObjectMapper json, ChatStreamBusRegistry streamBusRegistry,
                  LlmConfigService llmConfigService) {
        ToolRegistry toolRegistry = mock(ToolRegistry.class);
        RunningTurnStreamRegistry runningTurnStreamRegistry = new RunningTurnStreamRegistry();
        SessionFileService files = mock(SessionFileService.class);
        AgentManagement agentManagement = registry.get(AgentManagement.class);
        SessionOwnership ownership = new SessionOwnership(registry);
        ChatSetup setup = new ChatSetup(llmConfigService, EnvVarResolver.system(), null,
                WorkingDirPolicy.unrestricted(), ChatHost.NONE,
                new ConnectionChipComponent(toolRegistry, ChatConnectionSource.NONE),
                new ChatToolCatalog(toolRegistry, registry));
        ChatComposer composer = new ChatComposer(sessionManagement, agentManagement, files, runningTurnStreamRegistry, setup);
        DefaultChat defaultChat = new DefaultChat(agentManagement, sessionManagement, sessionStarter, registry, setup);
        ChatAgentCopyEditor agentCopyEditor = new ChatAgentCopyEditor(sessionManagement, agentManagement, setup, defaultChat);
        ChatToolDialog toolDialog = new ChatToolDialog(agentCopyEditor, composer, setup, agentManagement,
                new SubAgentTest(sessionManagement, sessionTurnService, registry));
        ChatConversationLoader conversationLoader = new ChatConversationLoader(sessionManagement, registry, json,
                runningTurnStreamRegistry, streamBusRegistry, files, setup);
        ChatShellPage shellPage = new ChatShellPage(sessionManagement, agentManagement, conversationLoader,
                streamBusRegistry, sessionTurnService, setup);
        ChatSessionLifecycle lifecycle = new ChatSessionLifecycle(sessionManagement, defaultChat);
        ChatStreamPublisher streamPublisher = new ChatStreamPublisher(registry, sessionManagement, runningTurnStreamRegistry, streamBusRegistry, sessionTurnService,
                conversationLoader, json);
        streamPublisher.watchSessions();
        ChatTurnControl turnControl = new ChatTurnControl(sessionManagement, sessionTurnService, streamBusRegistry,
                conversationLoader, streamPublisher);
        this.ownership = ownership;
        this.turnControl = turnControl;
        this.chatSession = new ChatSessionUiService(ownership, shellPage, lifecycle, agentCopyEditor, sessionManagement);
        this.chatSettings = new ChatSettingsUiService(ownership, agentCopyEditor, shellPage, lifecycle);
        this.turn = new TurnUiService(ownership, turnControl);
        this.runningTurn = new RunningTurnUiService(sessionTurnService, streamBusRegistry, ownership, streamPublisher, turnControl);
    }

    public static Object body(UiResponse response) {
        return switch (response) {
            case UiResponse.Page page -> page.page();
            case UiResponse.Patch patch -> patch.patch();
            default -> response;
        };
    }
}
