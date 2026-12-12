package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.api.service.ChatOpening;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionStreams;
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
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.mockito.Mockito.mock;

/** Chat UI tests: the chat's controllers and their parts, wired as the auto-configuration wires them. */
final class ChatUiFixture {

    final ChatUiController controller;
    final RunningTurnUiController runningTurn;

    ChatUiFixture(PluginRegistry registry, SessionTurns sessionTurns, ChatOpening chatOpener,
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
        this.controller = new ChatUiController(ownership, shellPage, agentEdit, toolChoice, directoryChoice, composer,
                turnControl);
        this.runningTurn = new RunningTurnUiController(sessionManagement, sessionTurns, sessionStreams, json,
                ownership, shellPage);
    }
}
