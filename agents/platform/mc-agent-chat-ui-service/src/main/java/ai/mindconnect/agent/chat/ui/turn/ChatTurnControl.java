package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.api.service.ConflictException;
import ai.mindconnect.agent.api.service.SessionTurnService;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Chat UI: starts, answers, regenerates and cancels the turns of a chat and deletes its messages; the
 * chat's stream draws what follows.
 */
public final class ChatTurnControl {

    private static final Logger log = LoggerFactory.getLogger(ChatTurnControl.class);

    private final SessionManagement sessionManagement;
    private final SessionTurnService sessionTurnService;
    private final ChatStreamBusRegistry streamBusRegistry;
    private final ChatConversationLoader conversationLoader;
    private final ChatStreamPublisher streamPublisher;

    public ChatTurnControl(SessionManagement sessionManagement, SessionTurnService sessionTurnService,
                           ChatStreamBusRegistry streamBusRegistry, ChatConversationLoader conversationLoader,
                           ChatStreamPublisher streamPublisher) {
        this.sessionManagement = sessionManagement;
        this.sessionTurnService = sessionTurnService;
        this.streamBusRegistry = streamBusRegistry;
        this.conversationLoader = conversationLoader;
        this.streamPublisher = streamPublisher;
    }

    public void submit(SessionId sessionId, String text) {
        submit(sessionId, List.of(new ContentPart.Text(text)));
    }

    public void answer(SessionId sessionId, String interruptionId, Boolean approved, Boolean remember, String text) {
        if (approved == null && (text == null || text.isBlank())) {
            return;
        }
        Map<String, Object> given = new HashMap<>();
        given.put("approved", approved);
        given.put("remember", Boolean.TRUE.equals(approved) ? remember : null);
        given.put("text", approved == null ? text : null);
        boolean delivered;
        try {
            delivered = sessionTurnService.submitResume(sessionId, InterruptionAnswer.of(interruptionId, given))
                    .notDelivered().isEmpty();
        } catch (ConflictException otherKind) {
            delivered = false;
        }
        log.info("POST /chat/sessions/{}/interruptions/answer interruption={} approved={} remember={} delivered={}",
                sessionId.value(), interruptionId, approved, remember, delivered);
    }

    public boolean regenerate(ManagedSession session, long seq) {
        SessionId sessionId = session.id();
        List<ContentPart> parts = sessionManagement.getMessages(sessionId).stream()
                .filter(m -> m.sequence() == seq)
                .filter(m -> m.message().type() == TurnMessage.Type.USER)
                .map(m -> m.message().content())
                .findFirst()
                .orElse(null);
        String text = parts == null ? null : parts.stream()
                .filter(ContentPart.Text.class::isInstance).map(part -> ((ContentPart.Text) part).text())
                .collect(Collectors.joining("\n"));
        if (parts == null || (text.isBlank() && parts.size() == 1)) {
            return false;
        }
        sessionManagement.deleteMessagesFrom(sessionId, seq);
        log.info("Regenerate session={} from seq={} (deleted to end, re-running turn)", sessionId, seq);
        streamPublisher.publish(sessionId, conversationLoader.load(session).headerOnly());
        submit(sessionId, parts);
        return true;
    }

    public UiPatch deleteMessages(ManagedSession session, long fromSeq, long toSeq) {
        log.info("DELETE /chat/sessions/{}/messages fromSeq={} toSeq={}", session.id().value(), fromSeq, toSeq);
        if (toSeq != Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Messages are deleted from one on to the end of the conversation");
        }
        sessionManagement.deleteMessagesFrom(session.id(), fromSeq);
        return conversationLoader.load(session).headerOnly();
    }

    public boolean cancel(SessionId sessionId) {
        boolean cancelled = sessionTurnService.cancel(sessionId);
        log.info("DELETE /chat/sessions/{}/chat → cancelled={}", sessionId.value(), cancelled);
        return cancelled;
    }

    private void submit(SessionId sessionId, List<ContentPart> input) {
        streamBusRegistry.bus(SessionOwnership.channelOf(sessionId));
        sessionTurnService.submit(sessionId, input, TurnListener.NOBODY);
    }
}
