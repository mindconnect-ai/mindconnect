package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionHandle;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.TurnHandle;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.ui.endpoint.UiEventSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Chat UI: the one listener of a chat's stream — holds a handle on the chat, hears its session tree and tells a
 * {@link Publisher} each turn to draw, late from the store if nobody watched it begin, and the open questions the
 * pages must show.
 */
public final class ChatSessionTreeWatcher implements AutoCloseable {

    public interface Publisher {

        TurnListener draw(TurnHandle turn, boolean late);

        void asked(Interruption question);

        void settled(Interruption question);

        void attached(UiEventSink page, List<Interruption> open);

        void redraw();
    }

    private static final Logger log = LoggerFactory.getLogger(ChatSessionTreeWatcher.class);

    private final SessionHandle chat;
    private final Publisher publisher;
    private final TurnId missed;
    private TurnId drawn;
    private TurnListener drawing;
    private final List<Interruption> shown = new ArrayList<>();

    public ChatSessionTreeWatcher(SessionHandle chat, Publisher publisher) {
        this.chat = chat;
        this.publisher = publisher;
        synchronized (this) {
            chat.listen(new SessionListener() {
                @Override
                public void onEvent(TurnEvent event) {
                    heard(event);
                }

                @Override
                public void onDelta(TurnDelta delta) {
                    heard(delta);
                }

                @Override
                public void onWaiting(Turn turn) {
                    stoodStill(turn);
                }

                @Override
                public void onEnded(Turn turn) {
                    over(turn);
                }

                @Override
                public void onEvent(SessionLifecycleEvent event) {
                }
            });
            this.missed = chat.findUnfinishedTurn().map(TurnHandle::turnId).orElse(null);
        }
    }

    private synchronized void heard(TurnEvent event) {
        event.as(EventType.MESSAGE_WRITTEN).map(TurnStreamEvent.MessageWritten::message)
                .filter(message -> message.type() == TurnMessage.Type.INTERRUPTION).ifPresent(question -> questionsChanged());
        if (drawing == null && event.sessionId().equals(chat.sessionId()) && !event.ofSubAgent() && !event.endsTurn()) {
            event.turnId().flatMap(chat::findTurn).ifPresent(turn -> {
                // A turn whose first message this is gets drawn even when it has ended meanwhile: its end is
                // still to be heard, and the end of the turn before it left it to be drawn by its own.
                if (!hasEnded(turn) || opens(turn, event)) {
                    begin(turn);
                } else if (event.is(EventType.MESSAGE_WRITTEN)) {
                    publisher.redraw();
                }
            });
        }
        if (drawing != null) {
            drawing.onEvent(event);
        }
    }

    private synchronized void heard(TurnDelta delta) {
        if (drawing == null && delta.sessionId().equals(chat.sessionId()) && !delta.ofSubAgent()) {
            chat.findTurn(delta.turnId()).filter(turn -> !hasEnded(turn)).ifPresent(this::begin);
        }
        if (drawing != null) {
            drawing.onDelta(delta);
        }
    }

    private synchronized void stoodStill(Turn turn) {
        questionsChanged();
        if (turn.id().equals(drawn)) {
            drawing.onWaiting(turn);
        }
    }

    private synchronized void over(Turn turn) {
        questionsChanged();
        if (turn.id().equals(drawn)) {
            TurnListener ending = drawing;
            drawn = null;
            drawing = null;
            ending.onEnded(turn);
        } else if (drawing == null) {
            publisher.redraw();
        }
    }

    public synchronized void pageAttached(UiEventSink page) {
        if (drawing == null) {
            chat.findUnfinishedTurn().ifPresent(this::begin);
        }
        publisher.attached(page, drawOpen());
    }

    private void questionsChanged() {
        try {
            drawOpen();
        } catch (RuntimeException e) {
            log.warn("The open questions of chat {} could not be drawn; they are with the next look",
                    chat.sessionId().value(), e);
        }
    }

    public synchronized List<Interruption> drawOpen() {
        List<Interruption> open = chat.getOpenInterruptions();
        for (Interruption question : List.copyOf(shown)) {
            if (!holds(open, question)) {
                publisher.settled(question);
                shown.remove(question);
            }
        }
        for (Interruption question : open) {
            if (!holds(shown, question)) {
                publisher.asked(question);
                shown.add(question);
            }
        }
        return open;
    }

    private static boolean holds(List<Interruption> questions, Interruption question) {
        return questions.stream().anyMatch(other -> Objects.equals(other.messageId(), question.messageId()));
    }

    private static boolean opens(TurnHandle turn, TurnEvent event) {
        List<TurnMessage> written = turn.getMessages();
        return !written.isEmpty() && event.as(EventType.MESSAGE_WRITTEN)
                .map(told -> told.message().id().equals(written.get(0).id())).orElse(false);
    }

    private static boolean hasEnded(TurnHandle turn) {
        return turn.getTurn().status().isFinal();
    }

    private void begin(TurnHandle turn) {
        drawn = turn.turnId();
        drawing = publisher.draw(turn, drawn.equals(missed));
    }

    @Override
    public void close() {
        chat.close();
    }
}
