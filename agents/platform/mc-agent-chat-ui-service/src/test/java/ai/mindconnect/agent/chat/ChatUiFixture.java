package ai.mindconnect.agent.chat;

import ai.mindconnect.agent.chat.ui.common.ChatComposer;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.common.ToolOffer;
import ai.mindconnect.agent.chat.ui.session.ChatAgentEdit;
import ai.mindconnect.agent.chat.ui.session.ChatSessionUiService;
import ai.mindconnect.agent.chat.ui.session.ChatSettingsUiService;
import ai.mindconnect.agent.chat.ui.session.ChatShellPage;
import ai.mindconnect.agent.chat.ui.session.DefaultChat;
import ai.mindconnect.agent.chat.ui.tool.ChatToolChoice;
import ai.mindconnect.agent.chat.ui.tool.SubAgentTest;
import ai.mindconnect.agent.chat.ui.turn.ChatDrawer;
import ai.mindconnect.agent.chat.ui.turn.ChatTurnControl;
import ai.mindconnect.agent.chat.ui.turn.ConversationFactory;
import ai.mindconnect.agent.chat.ui.turn.RunningTurnUiService;
import ai.mindconnect.agent.chat.ui.turn.TurnUiService;
import ai.mindconnect.agent.chat.ui.workingdir.ChatDirectoryChoice;
import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.ui.stream.ActiveStreams;
import ai.mindconnect.agent.chat.ui.stream.SessionStreams;
import ai.mindconnect.agent.management.directory.WorkingDirBrowser;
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

    public ChatUiFixture(PluginRegistry registry, SessionTurns sessionTurns, ChatOpening chatOpener,
                  SessionManagement sessionManagement, ObjectMapper json, SessionStreams sessionStreams,
                  LlmConfigService llmConfigService) {
        ToolRegistry toolRegistry = mock(ToolRegistry.class);
        ActiveStreams activeStreams = new ActiveStreams();
        SessionFileService files = mock(SessionFileService.class);
        AgentManagement agentManagement = registry.get(AgentManagement.class);
        SessionOwnership ownership = new SessionOwnership(registry);
        ChatSetup setup = new ChatSetup(llmConfigService, EnvVarResolver.system(), null,
                WorkingDirPolicy.unrestricted(), ChatHost.NONE,
                new ConnectionChipComponent(toolRegistry, ChatConnectionSource.NONE),
                new ToolOffer(toolRegistry, registry));
        ChatComposer composer = new ChatComposer(sessionManagement, agentManagement, files, activeStreams, setup);
        DefaultChat defaultChat = new DefaultChat(agentManagement, sessionManagement, chatOpener, registry, setup);
        ChatAgentEdit agentEdit = new ChatAgentEdit(sessionManagement, agentManagement, setup, defaultChat);
        ChatToolChoice toolChoice = new ChatToolChoice(agentEdit, composer, setup, agentManagement,
                new SubAgentTest(sessionManagement, sessionTurns, registry));
        ChatDirectoryChoice directoryChoice = new ChatDirectoryChoice(
                new WorkingDirBrowser(WorkingDirPolicy.unrestricted()), sessionManagement, composer);
        ConversationFactory conversationFactory = new ConversationFactory(sessionManagement, registry, json,
                activeStreams, sessionStreams, files, setup);
        ChatShellPage shellPage = new ChatShellPage(sessionManagement, agentManagement, conversationFactory,
                sessionStreams, sessionTurns, setup, defaultChat);
        ChatDrawer drawer = new ChatDrawer(registry, sessionManagement, activeStreams, sessionStreams, sessionTurns,
                conversationFactory, json);
        drawer.watchSessions();
        ChatTurnControl turnControl = new ChatTurnControl(sessionManagement, sessionTurns, registry, sessionStreams,
                conversationFactory, drawer);
        this.ownership = ownership;
        this.turnControl = turnControl;
        this.chatSession = new ChatSessionUiService(ownership, shellPage, agentEdit, sessionManagement);
        this.chatSettings = new ChatSettingsUiService(ownership, agentEdit, shellPage);
        this.turn = new TurnUiService(ownership, turnControl);
        this.runningTurn = new RunningTurnUiService(sessionTurns, sessionStreams, ownership, drawer);
    }

    public static Object body(UiResponse response) {
        return switch (response) {
            case UiResponse.Page page -> page.page();
            case UiResponse.Patch patch -> patch.patch();
            default -> response;
        };
    }
}
