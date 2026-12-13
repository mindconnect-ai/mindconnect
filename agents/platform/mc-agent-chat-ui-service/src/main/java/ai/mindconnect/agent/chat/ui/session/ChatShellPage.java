package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatSessionTreeWatcher;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.chat.ui.component.InterruptionListComponent;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Chat UI: the shell page, the user's chats beside the conversation of one. */
public final class ChatShellPage {

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final ChatConversationLoader conversationLoader;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final SessionTurnService sessionTurnService;
    private final ChatSetup setup;

    public ChatShellPage(SessionManagement sessionManagement, AgentManagement agentManagement,
                         ChatConversationLoader conversationLoader, ChatStreamBusRegistry streamBusRegistry,
                         SessionTurnService sessionTurnService, ChatSetup setup) {
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
        this.conversationLoader = conversationLoader;
        this.streamBusRegistry = streamBusRegistry;
        this.sessionTurnService = sessionTurnService;
        this.setup = setup;
    }

    public UiPage page(ManagedSession session, List<ManagedSession> sessions, ChatShellComponent.History history,
                       SeenChats seen) {
        var agent = ChatAgent.effective(sessionManagement, agentManagement, session);
        SessionId chatId = session.id();
        List<Interruption> open = streamBusRegistry.watch(SessionOwnership.channelOf(chatId))
                .map(ChatSessionTreeWatcher::drawOpen).orElseGet(() -> sessionTurnService.getOpenInterruptions(chatId));
        var chat = conversationLoader.load(session, agent);
        var connectionBadge = setup.connectionChipComponent().badge(session.userId(), agent.definition().tools()
                .stream().map(ToolBinding::toolName).toList()).orElse(null);
        var branches = ChatForkTree.around(sessionManagement, session);
        List<ManagedSession> listed = new ArrayList<>(sessions);
        branches.values().forEach(listed::addAll);
        var appShell = new ChatShellComponent(
                sessions, session, agent.definition().name(),
                chat.renderContent(InterruptionListComponent.render(chatId,
                                conversationLoader.interruptionCards(chatId, open)),
                        WaitingMessagesComponent.render(chatId, sessionTurnService.getWaitingMessages(chatId)),
                        connectionBadge), agentIcons())
                .withBranches(branches)
                .withActivity(conversationLoader.runningSessions(listed))
                .withUnseen(seen.unseen(sessions))
                .withHistory(history)
                .render();
        var page = UiPage.of("/chat/sessions/" + chatId.value(), appShell);
        if (!chat.activeStreams().isEmpty()) {
            page.setActiveStreams(chat.activeStreams());
        }
        return page;
    }

    public UiPage emptyPage() {
        return UiPage.of("/chat", ChatShellComponent.empty());
    }

    private Map<AgentId, String> agentIcons() {
        var icons = new HashMap<AgentId, String>();
        for (ManagedAgent a : agentManagement.getAgents()) {
            icons.put(ChatAgent.id(a), ChatAgent.icon(a));
        }
        return icons;
    }
}
