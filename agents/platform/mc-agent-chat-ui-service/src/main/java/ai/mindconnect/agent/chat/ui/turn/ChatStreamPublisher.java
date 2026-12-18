package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.common.ChatRuntime;
import ai.mindconnect.agent.chat.ui.stream.RunningTurnStreamRegistry;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.chat.ui.stream.StreamBus;
import ai.mindconnect.agent.chat.ui.stream.ChatSessionTreeWatcher;
import ai.mindconnect.agent.chat.ui.component.InterruptionListComponent;
import ai.mindconnect.agent.chat.ui.component.MessageComponent;
import ai.mindconnect.agent.chat.ui.component.SubAgentMessage;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.chat.ui.component.ChatConversationComponent;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnHistory;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Chat UI: watches every chat a page listens to and draws its turns and open questions as patches on the
 * chat's stream, whoever started the turn and wherever it is answered.
 */
public final class ChatStreamPublisher {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamPublisher.class);

    private final ChatRuntime runtime;
    private final SessionManagement sessionManagement;
    private final RunningTurnStreamRegistry runningTurnStreamRegistry;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final ChatConversationLoader conversationLoader;
    private final ObjectMapper objectMapper;

    public ChatStreamPublisher(ChatRuntime runtime, RunningTurnStreamRegistry runningTurnStreamRegistry,
                               ChatStreamBusRegistry streamBusRegistry, ChatConversationLoader conversationLoader,
                               ObjectMapper objectMapper) {
        this.runtime = runtime;
        this.sessionManagement = runtime.sessionManagement();
        this.runningTurnStreamRegistry = runningTurnStreamRegistry;
        this.streamBusRegistry = streamBusRegistry;
        this.conversationLoader = conversationLoader;
        this.objectMapper = objectMapper;
    }

    public void watchSessions() {
        streamBusRegistry.watchWith(channelId -> SessionOwnership.sessionIdOf(channelId)
                .flatMap(runtime::openChatAsSystem)
                .map(chat -> new ChatSessionTreeWatcher(chat, publisherOf(chat)))
                .orElse(null));
    }

    public String publish(SessionId chat, UiPatch patch) {
        return publish(streamBusRegistry.bus(SessionOwnership.channelOf(chat)), patch);
    }

    String publish(StreamBus bus, UiPatch patch) {
        return publishPatch(json -> bus.publish("patch", json), patch);
    }

    String json(UiPatch patch) {
        try {
            return objectMapper.writeValueAsString(patch);
        } catch (Exception e) {
            log.warn("Failed to serialise SSE patch", e);
            return null;
        }
    }

    UiPatch waitingList(ManagedSessionHandle chat) {
        return WaitingMessagesComponent.replace(chat.sessionId(), chat.getWaitingMessages());
    }

    boolean callsClosed(ManagedSessionHandle chat, TurnId turn) {
        return TurnHistory.allToolCallDone(chat.findTurn(turn).map(TurnHandle::getMessages).orElse(List.of()));
    }

    UUID callerOf(SessionId subSession) {
        return sessionManagement.findSession(subSession).flatMap(ManagedSession::parentId)
                .map(TurnPatchPublisher::taskOf).orElse(null);
    }

    /** The conversation as it stood when {@code ended} ended, without what a turn begun since wrote. */
    ChatConversationComponent storedConversation(ManagedSessionHandle chat, TurnId ended) {
        return conversationLoader.loadAsEnded(chat, ended);
    }

    void release(RunningTurnStreamRegistry.Handle handle) {
        runningTurnStreamRegistry.deregister(handle);
    }

    static UiPatch userSaid(ChatConversationComponent view, SessionId chat, TurnMessage message) {
        return SubAgentMessage.of(message.text())
                .map(said -> view.steeredBySubAgent(said.speaker(), said.bubble()))
                .orElseGet(() -> view.userSaid(MessageComponent.userBubble(chat, message)));
    }

    private ChatSessionTreeWatcher.Publisher publisherOf(ManagedSessionHandle chatHandle) {
        SessionId chat = chatHandle.sessionId();
        return new ChatSessionTreeWatcher.Publisher() {
            @Override
            public TurnListener draw(TurnHandle turn, boolean late) {
                return drawTurn(chatHandle, turn, late);
            }

            @Override
            public void asked(Interruption question) {
                publish(InterruptionListComponent.append(chat, conversationLoader.interruptionCard(chat, question)));
            }

            @Override
            public void settled(Interruption question) {
                publish(InterruptionListComponent.remove(question));
            }

            @Override
            public void attached(UiEventSink page, List<Interruption> open) {
                UiPatch replacement = InterruptionListComponent.replace(chat,
                        conversationLoader.interruptionCards(chat, open));
                streamBusRegistry.find(SessionOwnership.channelOf(chat)).ifPresent(bus ->
                        publishPatch(json -> bus.publishTo(page, "patch", json), replacement));
            }

            @Override
            public void redraw() {
                sessionManagement.findSession(chat).ifPresent(session ->
                        publish(conversationLoader.load(chatHandle, session).headerOnly()));
            }

            private void publish(UiPatch patch) {
                streamBusRegistry.find(SessionOwnership.channelOf(chat)).ifPresent(bus -> ChatStreamPublisher.this.publish(bus, patch));
            }
        };
    }

    private TurnListener drawTurn(ManagedSessionHandle chat, TurnHandle turn, boolean late) {
        Optional<ManagedSession> stored = sessionManagement.findSession(chat.sessionId());
        if (stored.isEmpty()) {
            return event -> { };
        }
        var session = stored.get();
        log.info("Drawing turn {} of session {}{}", turn.turnId().value(), session.id().value(),
                late ? ", from what is stored" : "");
        var agent = conversationLoader.agentOf(session);
        String channelId = SessionOwnership.channelOf(session.id());
        var handle = new RunningTurnStreamRegistry.Handle(channelId, turn.turnId(), ChatConversationLoader.agentLabel(agent),
                "/chat/sessions/" + session.id().value(), Instant.now(), chat::cancel);
        runningTurnStreamRegistry.register(handle);
        streamBusRegistry.turnStarted(channelId);
        TurnPatchPublisher drawing = new TurnPatchPublisher(this, streamBusRegistry, objectMapper, chat, turn.turnId(),
                handle, conversationLoader.load(chat, session, agent));
        if (late) {
            drawing.join(turn.getMessages());
            Turn standing = turn.getTurn();
            if (standing.waitsForAnswer()) {
                drawing.onWaiting(standing);
            }
        } else {
            drawing.begin();
        }
        return drawing;
    }

    private String publishPatch(Consumer<String> stream, UiPatch patch) {
        try {
            String json = objectMapper.writeValueAsString(patch);
            stream.accept(json);
            return json;
        } catch (Exception e) {
            log.warn("Failed to publish SSE patch", e);
            return null;
        }
    }
}
