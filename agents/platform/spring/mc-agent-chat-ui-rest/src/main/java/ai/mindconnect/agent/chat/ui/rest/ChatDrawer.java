package ai.mindconnect.agent.chat.ui.rest;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.SessionTurns;
import ai.mindconnect.agent.chat.service.ActiveStreams;
import ai.mindconnect.agent.chat.service.SessionStreams;
import ai.mindconnect.agent.chat.service.StreamBus;
import ai.mindconnect.agent.chat.service.TurnWatch;
import ai.mindconnect.agent.chat.ui.component.InterruptionListComponent;
import ai.mindconnect.agent.chat.ui.component.MessageComponent;
import ai.mindconnect.agent.chat.ui.component.SubAgentMessage;
import ai.mindconnect.agent.chat.ui.component.WaitingMessagesComponent;
import ai.mindconnect.agent.chat.ui.page.ChatPage;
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
import ai.mindconnect.ui.model.UiPatch;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Chat UI: watches every chat a page listens to and draws its turns and open questions as patches on the
 * chat's stream, whoever started the turn and wherever it is answered.
 */
public final class ChatDrawer {

    private static final Logger log = LoggerFactory.getLogger(ChatDrawer.class);

    private final PluginRegistry registry;
    private final SessionManagement sessionManagement;
    private final ActiveStreams activeStreams;
    private final SessionStreams sessionStreams;
    private final SessionTurns sessionTurns;
    private final ConversationFactory conversationFactory;
    private final ObjectMapper objectMapper;
    private final SessionService sessionService;

    public ChatDrawer(PluginRegistry registry, SessionManagement sessionManagement, ActiveStreams activeStreams,
                      SessionStreams sessionStreams, SessionTurns sessionTurns,
                      ConversationFactory conversationFactory, ObjectMapper objectMapper) {
        this.registry = registry;
        this.sessionManagement = sessionManagement;
        this.activeStreams = activeStreams;
        this.sessionStreams = sessionStreams;
        this.sessionTurns = sessionTurns;
        this.conversationFactory = conversationFactory;
        this.objectMapper = objectMapper;
        this.sessionService = registry.get(SessionService.class);
    }

    public void watchSessions() {
        var turnService = registry.get(TurnService.class);
        sessionStreams.watchWith(channelId -> SessionOwnership.sessionIdOf(channelId)
                .map(chat -> new TurnWatch(sessionService, turnService, chat, drawerOf(chat)))
                .orElse(null));
    }

    public String publish(SessionId chat, UiPatch patch) {
        return publish(sessionStreams.bus(SessionOwnership.channelOf(chat)), patch);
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
        return WaitingMessagesComponent.replace(chat, sessionTurns.getWaitingMessages(chat));
    }

    UUID callerOf(SessionId subSession) {
        return sessionService.findSession(subSession).flatMap(Session::parentId).map(TurnDrawing::taskOf).orElse(null);
    }

    boolean callsClosed(SessionId chat, TurnId turn) {
        return TurnHistory.allToolCallDone(registry.get(TurnService.class).getMessages(chat, turn));
    }

    ChatPage storedPage(SessionId chat) {
        return conversationFactory.storedChatPage(chat);
    }

    void release(ActiveStreams.Handle handle) {
        activeStreams.deregister(handle);
    }

    static UiPatch userSaid(ChatPage view, SessionId chat, TurnMessage message) {
        return SubAgentMessage.of(message.text())
                .map(said -> view.steeredBySubAgent(said.speaker(), said.bubble()))
                .orElseGet(() -> view.userSaid(MessageComponent.userBubble(chat, message)));
    }

    private TurnWatch.Drawer drawerOf(SessionId chat) {
        return new TurnWatch.Drawer() {
            @Override
            public TurnListener draw(TurnId turn, boolean late) {
                return drawTurn(chat, turn, late);
            }

            @Override
            public void asked(Interruption question) {
                publish(InterruptionListComponent.append(chat, conversationFactory.interruptionCard(chat, question)));
            }

            @Override
            public void settled(Interruption question) {
                publish(InterruptionListComponent.remove(question));
            }

            @Override
            public void attached(SseEmitter page, List<Interruption> open) {
                UiPatch replacement = InterruptionListComponent.replace(chat,
                        conversationFactory.interruptionCards(chat, open));
                sessionStreams.find(SessionOwnership.channelOf(chat)).ifPresent(bus ->
                        publishPatch(json -> bus.publishTo(page, "patch", json), replacement));
            }

            @Override
            public void redraw() {
                if (sessionService.findSession(chat).isPresent()) {
                    publish(storedPage(chat).headerOnly());
                }
            }

            private void publish(UiPatch patch) {
                sessionStreams.find(SessionOwnership.channelOf(chat)).ifPresent(bus -> ChatDrawer.this.publish(bus, patch));
            }
        };
    }

    private TurnListener drawTurn(SessionId chat, TurnId turn, boolean late) {
        if (sessionService.findSession(chat).isEmpty()) {
            return event -> { };
        }
        var session = sessionManagement.getSession(chat);
        log.info("Drawing turn {} of session {}{}", turn.value(), chat.value(), late ? ", from what is stored" : "");
        var agent = conversationFactory.agentOf(session);
        String channelId = SessionOwnership.channelOf(chat);
        var handle = new ActiveStreams.Handle(channelId, turn, ConversationFactory.agentLabel(agent),
                "/chat/sessions/" + chat.value(), Instant.now(), () -> sessionTurns.cancel(chat));
        activeStreams.register(handle);
        sessionStreams.turnStarted(channelId);
        TurnDrawing drawing = new TurnDrawing(this, sessionStreams, objectMapper, chat, turn, handle,
                conversationFactory.chatPage(session, agent));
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
