package ai.mindconnect.agent.chat.ui.session;

import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.chat.ui.turn.ConversationFactory;
import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.ui.stream.SessionStreams;
import ai.mindconnect.agent.chat.ui.stream.TurnWatch;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Chat UI: the shell page — the user's chats beside the conversation of one — and the chats opened,
 * renamed or deleted on the way to it.
 */
public final class ChatShellPage {

    private static final Logger log = LoggerFactory.getLogger(ChatShellPage.class);

    private final SessionManagement sessionManagement;
    private final AgentManagement agentManagement;
    private final ConversationFactory conversationFactory;
    private final SessionStreams sessionStreams;
    private final SessionTurns sessionTurns;
    private final ChatSetup setup;
    private final DefaultChat defaultChat;

    public ChatShellPage(SessionManagement sessionManagement, AgentManagement agentManagement,
                         ConversationFactory conversationFactory, SessionStreams sessionStreams,
                         SessionTurns sessionTurns, ChatSetup setup, DefaultChat defaultChat) {
        this.sessionManagement = sessionManagement;
        this.agentManagement = agentManagement;
        this.conversationFactory = conversationFactory;
        this.sessionStreams = sessionStreams;
        this.sessionTurns = sessionTurns;
        this.setup = setup;
        this.defaultChat = defaultChat;
    }

    public UiPage page(ManagedSession session, List<ManagedSession> sessions, ChatShellComponent.History history,
                       SeenChats seen) {
        var agent = ChatAgent.effective(sessionManagement, agentManagement, session);
        SessionId chatId = session.id();
        List<Interruption> open = sessionStreams.watch(SessionOwnership.channelOf(chatId))
                .map(TurnWatch::drawOpen).orElseGet(() -> sessionTurns.getOpenInterruptions(chatId));
        var chat = conversationFactory.chatPage(session, agent);
        var connectionBadge = setup.connectionChipComponent().badge(session.userId(), agent.definition().tools()
                .stream().map(ToolBinding::toolName).toList()).orElse(null);
        var branches = ChatForkTree.around(sessionManagement, session);
        List<ManagedSession> listed = new ArrayList<>(sessions);
        branches.values().forEach(listed::addAll);
        var appShell = new ChatShellComponent(
                sessions, session, agent.definition().name(),
                chat.renderContent(InterruptionListComponent.render(chatId,
                                conversationFactory.interruptionCards(chatId, open)),
                        WaitingMessagesComponent.render(chatId, sessionTurns.getWaitingMessages(chatId)),
                        connectionBadge), agentIcons())
                .withBranches(branches)
                .withActivity(conversationFactory.runningSessions(listed))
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

    public List<ManagedSession> chats(UserId user) {
        return sessionManagement.getSessions(user).stream()
                .filter(session -> ManagedSession.CHAT.equals(session.type()))
                .toList();
    }

    public List<ManagedSession> historyOf(UserId user, ManagedSession session) {
        if (ManagedSession.CHAT.equals(session.type())) {
            return chats(user);
        }
        String agentId = session.agentId().map(AgentId::value).orElse(null);
        return sessionManagement.getSessions(user).stream()
                .filter(listed -> session.type().equals(listed.type())
                        && Objects.equals(listed.agentId().map(AgentId::value).orElse(null), agentId))
                .toList();
    }

    public boolean written(ManagedSession chat) {
        try {
            return !sessionManagement.getMessages(chat.id()).isEmpty();
        } catch (RuntimeException e) {
            log.debug("Could not tell whether chat {} is empty: {}", chat.id(), e.toString());
            return true;
        }
    }

    public ManagedSession create(UserId user) {
        var session = defaultChat.open(user);
        log.info("New chat {}", session.id());
        return session;
    }

    public Optional<ManagedSession> start(AgentId agentId, UserId user, String type) {
        return defaultChat.open(agentId, user, type);
    }

    public ManagedSession rename(SessionId sessionId, String title) {
        if (title != null && !title.isBlank()) {
            sessionManagement.rename(sessionId, title.trim());
        }
        return sessionManagement.getSession(sessionId);
    }

    public ManagedSession deleteToNewest(SessionId sessionId, UserId user) {
        sessionManagement.delete(sessionId);
        log.info("Chat {} deleted", sessionId);
        var sessions = chats(user);
        return sessions.isEmpty() ? defaultChat.open(user) : sessions.get(0);
    }

    private Map<AgentId, String> agentIcons() {
        var icons = new HashMap<AgentId, String>();
        for (ManagedAgent a : agentManagement.getAgents()) {
            icons.put(ChatAgent.id(a), ChatAgent.icon(a));
        }
        return icons;
    }
}
