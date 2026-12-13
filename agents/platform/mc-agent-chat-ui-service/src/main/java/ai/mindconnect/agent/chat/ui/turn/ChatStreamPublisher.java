package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionTurnService;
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
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.ui.endpoint.UiEventSink;
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Chat UI: watches every chat a page listens to and draws its turns and open questions as patches on the
 * chat's stream, whoever started the turn and wherever it is answered.
 */
public final class ChatStreamPublisher {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamPublisher.class);

    private final PluginRegistry registry;
    private final SessionManagement sessionManagement;
    private final RunningTurnStreamRegistry runningTurnStreamRegistry;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final SessionTurnService sessionTurnService;
    private final ChatConversationLoader conversationLoader;
    private final ObjectMapper objectMapper;
    private final SessionService sessionService;

    public ChatStreamPublisher(PluginRegistry registry, SessionManagement sessionManagement,
                               RunningTurnStreamRegistry runningTurnStreamRegistry,
                      ChatStreamBusRegistry streamBusRegistry, SessionTurnService sessionTurnService,
                      ChatConversationLoader conversationLoader, ObjectMapper objectMapper) {
        this.registry = registry;
        this.sessionManagement = sessionManagement;
        this.runningTurnStreamRegistry = runningTurnStreamRegistry;
        this.streamBusRegistry = streamBusRegistry;
        this.sessionTurnService = sessionTurnService;
        this.conversationLoader = conversationLoader;
        this.objectMapper = objectMapper;
        this.sessionService = registry.get(SessionService.class);
    }

    public void watchSessions() {
        var turnService = registry.get(TurnService.class);
        streamBusRegistry.watchWith(channelId -> SessionOwnership.sessionIdOf(channelId)
                .map(chat -> new ChatSessionTreeWatcher(sessionService, turnService, chat, publisherOf(chat)))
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

    UiPatch waitingList(SessionId chat) {
        return WaitingMessagesComponent.replace(chat, sessionTurnService.getWaitingMessages(chat));
    }

    UUID callerOf(SessionId subSession) {
        return sessionService.findSession(subSession).flatMap(Session::parentId).map(TurnPatchPublisher::taskOf).orElse(null);
    }

    boolean callsClosed(SessionId chat, TurnId turn) {
        return TurnHistory.allToolCallDone(registry.get(TurnService.class).getMessages(chat, turn));
    }

    ChatConversationComponent storedConversation(SessionId chat) {
        return conversationLoader.load(chat);
    }

    void release(RunningTurnStreamRegistry.Handle handle) {
        runningTurnStreamRegistry.deregister(handle);
    }

    static UiPatch userSaid(ChatConversationComponent view, SessionId chat, TurnMessage message) {
        return SubAgentMessage.of(message.text())
                .map(said -> view.steeredBySubAgent(said.speaker(), said.bubble()))
                .orElseGet(() -> view.userSaid(MessageComponent.userBubble(chat, message)));
    }

    private ChatSessionTreeWatcher.Publisher publisherOf(SessionId chat) {
        return new ChatSessionTreeWatcher.Publisher() {
            @Override
            public TurnListener draw(TurnId turn, boolean late) {
                return drawTurn(chat, turn, late);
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
                if (sessionService.findSession(chat).isPresent()) {
                    publish(storedConversation(chat).headerOnly());
                }
            }

            private void publish(UiPatch patch) {
                streamBusRegistry.find(SessionOwnership.channelOf(chat)).ifPresent(bus -> ChatStreamPublisher.this.publish(bus, patch));
            }
        };
    }

    private TurnListener drawTurn(SessionId chat, TurnId turn, boolean late) {
        if (sessionService.findSession(chat).isEmpty()) {
            return event -> { };
        }
        var session = sessionManagement.getSession(chat);
        log.info("Drawing turn {} of session {}{}", turn.value(), chat.value(), late ? ", from what is stored" : "");
        var agent = conversationLoader.agentOf(session);
        String channelId = SessionOwnership.channelOf(chat);
        var handle = new RunningTurnStreamRegistry.Handle(channelId, turn, ChatConversationLoader.agentLabel(agent),
                "/chat/sessions/" + chat.value(), Instant.now(), () -> sessionTurnService.cancel(chat));
        runningTurnStreamRegistry.register(handle);
        streamBusRegistry.turnStarted(channelId);
        TurnPatchPublisher drawing = new TurnPatchPublisher(this, streamBusRegistry, objectMapper, chat, turn, handle,
                conversationLoader.load(session, agent));
        if (late) {
            var turns = registry.get(TurnService.class);
            drawing.join(turns.getMessages(chat, turn));
            turns.findTurn(turn).filter(Turn::waitsForAnswer).ifPresent(drawing::waiting);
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
