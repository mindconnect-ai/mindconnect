package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.turn.ChatConversationLoader;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatShellComponent;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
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
    private final ChatConversationContentLoader conversationContentLoader;

    public ChatShellPage(ChatRuntime runtime, ChatConversationLoader conversationLoader,
                         ChatConversationContentLoader conversationContentLoader) {
        this.sessionManagement = runtime.sessionManagement();
        this.agentManagement = runtime.agentManagement();
        this.conversationLoader = conversationLoader;
        this.conversationContentLoader = conversationContentLoader;
    }

    public UiPage page(ManagedSession session, List<ManagedSession> sessions, ChatShellComponent.History history,
                       SeenChats seen) {
        var agent = ChatAgent.effective(sessionManagement, agentManagement, session);
        SessionId chatId = session.id();
        var conversation = conversationContentLoader.load(session, agent);
        var branches = ChatForkTree.around(sessionManagement, session);
        List<ManagedSession> listed = new ArrayList<>(sessions);
        branches.values().forEach(listed::addAll);
        var appShell = new ChatShellComponent(
                sessions, session, agent.definition().name(), conversation.content(), agentIcons())
                .withBranches(branches)
                .withActivity(conversationLoader.runningSessions(listed))
                .withUnseen(seen.unseen(sessions))
                .withHistory(history)
                .render();
        var page = UiPage.of("/chat/sessions/" + chatId.value(), appShell);
        if (!conversation.activeStreams().isEmpty()) {
            page.setActiveStreams(conversation.activeStreams());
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
