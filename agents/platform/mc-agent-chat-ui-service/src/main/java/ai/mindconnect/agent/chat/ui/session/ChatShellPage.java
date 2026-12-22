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
import ai.mindconnect.agent.ui.shared.ChatHost;
import ai.mindconnect.ui.model.UiMenuItem;
import ai.mindconnect.ui.model.UiNode;
import ai.mindconnect.ui.model.UiPage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Chat UI: the shell page, the user's chats beside the conversation of one. */
public final class ChatShellPage {

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final ChatConversationLoader conversationLoader;
    private final ChatConversationContentLoader conversationContentLoader;

    private final ChatHost chatHost;

    public ChatShellPage(ChatRuntime runtime, ChatConversationLoader conversationLoader,
                         ChatConversationContentLoader conversationContentLoader, ChatHost chatHost) {
        this.chatHost = chatHost;
        this.sessionManagement = runtime.sessionManagement();
        this.agentManagement = runtime.agentManagement();
        this.conversationLoader = conversationLoader;
        this.conversationContentLoader = conversationContentLoader;
    }

    public UiPage page(ManagedSession session, List<ManagedSession> sessions, ChatShellComponent.History history) {
        var agent = ChatAgent.effective(sessionManagement, agentManagement, session);
        SessionId chatId = session.id();
        var conversation = conversationContentLoader.load(session, agent);
        var appShell = history(session, sessions, agent.definition().name(), conversation.content(),
                ChatForkTree.around(sessionManagement, session))
                .withHistory(history)
                .withHostedHistory(ChatShellComponent.historyInHost(chatHost, session))
                .render();
        var page = UiPage.of("/chat/sessions/" + chatId.value(), appShell);
        if (!conversation.activeStreams().isEmpty()) {
            page.setActiveStreams(conversation.activeStreams());
        }
        return page;
    }

    /** The user's chats as the rows a host's menu lists on every page, the branches of a chat under it. */
    List<UiMenuItem> menuRows(List<ManagedSession> sessions) {
        Map<SessionId, List<ManagedSession>> branches = new LinkedHashMap<>();
        sessions.stream().filter(ChatMark::isBranched)
                .forEach(branched -> branches.putAll(ChatForkTree.around(sessionManagement, branched)));
        return history(null, sessions, null, null, branches).rows();
    }

    UiMenuItem newChat() {
        return history(null, List.of(), null, null, Map.of()).newChat();
    }

    private ChatShellComponent history(ManagedSession shown, List<ManagedSession> sessions, String agentName,
                                       UiNode content, Map<SessionId, List<ManagedSession>> branches) {
        List<ManagedSession> listed = new ArrayList<>(sessions);
        branches.values().forEach(listed::addAll);
        return new ChatShellComponent(sessions, shown, agentName, content, agentIcons())
                .withBranches(branches)
                .withActivity(conversationLoader.runningSessions(listed))
                .withUnseen(ChatMark.newAmong(sessions, shown));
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
