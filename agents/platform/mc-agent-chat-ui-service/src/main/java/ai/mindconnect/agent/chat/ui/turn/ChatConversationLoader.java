package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.common.ChatSetup;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionFileService;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.component.ChatAgent;
import ai.mindconnect.agent.chat.ui.component.ChatConversationComponent;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.management.domain.ManagedAgent;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.management.port.in.AgentManagement;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.plugin.memory.MemoryInspection;
import ai.mindconnect.agent.plugin.memory.WorkingMemory;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiList;
import ai.mindconnect.ui.model.UiPage;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Chat UI: the conversation of a chat as stored now — messages, the cards of the sub-agents they called and
 * the questions still open — with the stream a page of it listens to and the agent it runs on.
 */
public final class ChatConversationLoader {

    private static final Logger log = LoggerFactory.getLogger(ChatConversationLoader.class);

    private final SessionManagement sessionManagement;
    private final Optional<MemoryInspection> memoryInspection;
    private final ObjectMapper objectMapper;
    private final RunningTurnStreamRegistry runningTurnStreamRegistry;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final SessionFileService sessionFileService;
    private final ChatSetup setup;
    private final AgentManagement agentManagement;
    private final SubAgentCardFactory subAgentCardFactory;
    private final InterruptionCardFactory interruptionCardFactory;

    public ChatConversationLoader(ChatRuntime runtime, ObjectMapper objectMapper,
                                  RunningTurnStreamRegistry runningTurnStreamRegistry, ChatStreamBusRegistry streamBusRegistry,
                                  SessionFileService sessionFileService, ChatSetup setup) {
        this.sessionManagement = runtime.sessionManagement();
        this.memoryInspection = runtime.memoryInspection();
        this.objectMapper = objectMapper;
        this.runningTurnStreamRegistry = runningTurnStreamRegistry;
        this.streamBusRegistry = streamBusRegistry;
        this.sessionFileService = sessionFileService;
        this.setup = setup;
        this.agentManagement = runtime.agentManagement();
        this.subAgentCardFactory = new SubAgentCardFactory(runtime, objectMapper);
        this.interruptionCardFactory = new InterruptionCardFactory(objectMapper, sessionManagement);
    }

    public ChatConversationComponent load(SessionHandle chat) {
        return load(chat, sessionManagement.getSession(chat.sessionId()));
    }

    public ChatConversationComponent load(SessionHandle chat, ManagedSession session) {
        return load(chat, session, agentOf(session));
    }

    public ChatConversationComponent load(SessionHandle chat, ManagedSession session, ManagedAgent agent) {
        var history = sessionManagement.getMessages(session.id());
        var memory = safeMemorySnapshot(session.id());
        String channelId = SessionOwnership.channelOf(session.id());
        var handleOpt = runningTurnStreamRegistry.findHandle(channelId);
        var page = new ChatConversationComponent(session, agent, history, memory, handleOpt.isPresent(),
                subAgentCardFactory.reader(chat, handleOpt.map(RunningTurnStreamRegistry.Handle::turn).orElse(null)), objectMapper)
                .withModelLabel(setup.modelLabel(ChatAgent.model(agent)))
                .withChatHost(setup.chatHost())
                .withOfferedTools(setup.toolCatalog().names());
        page.withAttachments(sessionFileService.attachments(session.id()));
        page.withDirChoice(setup.dirChoice());
        page.withVoice(setup.voicePath());
        long lastSeq = streamBusRegistry.lastSeq(channelId);
        String agentLabel = agentLabel(agent);
        String returnLabel = session.title().filter(title -> !title.isBlank()).orElse(agentLabel);
        page.withActiveStreams(List.of(UiPage.ActiveStream.of(
                channelId,
                "/chat/streams/" + channelId + "/sse?lastSeq=" + lastSeq,
                handleOpt.map(RunningTurnStreamRegistry.Handle::label).orElse(agentLabel),
                "/chat/sessions/" + session.id().value(),
                returnLabel)));
        return page;
    }

    public Set<SessionId> runningSessions(List<ManagedSession> sessions) {
        Set<SessionId> running = new HashSet<>();
        for (var s : sessions) {
            SessionId id = s.id();
            if (runningTurnStreamRegistry.findHandle(SessionOwnership.channelOf(id)).isPresent()) running.add(id);
        }
        return running;
    }

    public List<UiList.Item> interruptionCards(SessionId chat, List<Interruption> open) {
        return interruptionCardFactory.cards(chat, open);
    }

    public UiList.Item interruptionCard(SessionId chat, Interruption question) {
        return interruptionCardFactory.card(chat, question);
    }

    public ManagedAgent agentOf(ManagedSession session) {
        return ChatAgent.effective(sessionManagement, agentManagement, session);
    }

    public static String agentLabel(ManagedAgent agent) {
        return agent.definition().name() != null ? agent.definition().name() : "Agent";
    }

    private WorkingMemory safeMemorySnapshot(SessionId sessionId) {
        try {
            return memoryInspection.map(inspection -> inspection.inspect(sessionId)).orElse(null);
        } catch (Exception e) {
            log.warn("Failed to load working memory for session {}: {}", sessionId, e.getMessage());
            return null;
        }
    }
}
