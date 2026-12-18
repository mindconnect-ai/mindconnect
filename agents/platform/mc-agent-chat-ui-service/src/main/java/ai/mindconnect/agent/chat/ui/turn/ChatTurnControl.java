package ai.mindconnect.agent.chat.ui.turn;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.chat.ui.stream.ChatStreamBusRegistry;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.Remember;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.management.port.in.ManagedSessionHandle;
import ai.mindconnect.agent.session.domain.SessionTurnRequest;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.ui.shared.SessionOwnership;
import ai.mindconnect.ui.model.UiPatch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Chat UI: starts, answers, steers, regenerates and cancels the turns of a chat, takes back what waits and
 * deletes its messages; the chat's stream draws what follows.
 */
public final class ChatTurnControl {

    private static final Logger log = LoggerFactory.getLogger(ChatTurnControl.class);

    private final ChatStreamBusRegistry streamBusRegistry;
    private final ChatConversationLoader conversationLoader;
    private final ChatStreamPublisher streamPublisher;

    public ChatTurnControl(ChatStreamBusRegistry streamBusRegistry, ChatConversationLoader conversationLoader,
                           ChatStreamPublisher streamPublisher) {
        this.streamBusRegistry = streamBusRegistry;
        this.conversationLoader = conversationLoader;
        this.streamPublisher = streamPublisher;
    }

    public void submit(ManagedSessionHandle chat, String text) {
        submit(chat, SessionTurnRequest.text(text));
    }

    public void answer(ManagedSessionHandle chat, String interruptionId, Boolean approved, Boolean remember, String text) {
        if (approved == null && (text == null || text.isBlank())) {
            return;
        }
        InterruptionAnswer answer = approved == null ? InterruptionAnswer.text(interruptionId, text)
                : InterruptionAnswer.approval(interruptionId, approved, approved && Boolean.TRUE.equals(remember)
                        ? Optional.of(Remember.SESSION) : Optional.empty());
        boolean delivered = chat.submitResume(List.of(answer)).notDelivered().isEmpty();
        log.info("POST /chat/sessions/{}/interruptions/answer interruption={} approved={} remember={} delivered={}",
                chat.sessionId().value(), interruptionId, approved, remember, delivered);
    }

    public void say(ManagedSessionHandle chat, String text, boolean steer) {
        boolean steered = steer && chat.steer(text).isPresent();
        if (!steered) {
            submit(chat, SessionTurnRequest.text(text));
        }
        log.info("Chat {}: message {}", chat.sessionId().value(),
                steered ? "said into the running turn" : "sent as a turn of its own");
        showWaiting(chat);
    }

    public void withdrawMessage(ManagedSessionHandle chat, String messageId) {
        boolean withdrawn = chat.withdrawMessage(messageId);
        log.info("Chat {}: waiting message {} withdrawn={}", chat.sessionId().value(), messageId, withdrawn);
        showWaiting(chat);
    }

    public boolean regenerate(ManagedSessionHandle chat, long seq) {
        SessionId sessionId = chat.sessionId();
        List<ContentPart> parts = chat.getManagedMessages().stream()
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
        chat.deleteMessagesInRange(seq, Long.MAX_VALUE);
        log.info("Regenerate session={} from seq={} (deleted to end, re-running turn)", sessionId, seq);
        streamPublisher.publish(sessionId, conversationLoader.load(chat).headerOnly());
        submit(chat, SessionTurnRequest.of(parts));
        return true;
    }

    public UiPatch deleteMessages(ManagedSessionHandle chat, long fromSeq, long toSeq) {
        log.info("DELETE /chat/sessions/{}/messages fromSeq={} toSeq={}", chat.sessionId().value(), fromSeq, toSeq);
        if (toSeq != Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Messages are deleted from one on to the end of the conversation");
        }
        chat.deleteMessagesInRange(fromSeq, Long.MAX_VALUE);
        return conversationLoader.load(chat).headerOnly();
    }

    public boolean cancel(ManagedSessionHandle chat) {
        boolean cancelled = chat.cancel().isPresent();
        log.info("DELETE /chat/sessions/{}/chat → cancelled={}", chat.sessionId().value(), cancelled);
        return cancelled;
    }

    private void submit(ManagedSessionHandle chat, SessionTurnRequest request) {
        streamBusRegistry.bus(SessionOwnership.channelOf(chat.sessionId()));
        chat.submit(request, TurnListener.NOBODY);
    }

    private void showWaiting(ManagedSessionHandle chat) {
        streamPublisher.publish(chat.sessionId(), streamPublisher.waitingList(chat));
    }
}
