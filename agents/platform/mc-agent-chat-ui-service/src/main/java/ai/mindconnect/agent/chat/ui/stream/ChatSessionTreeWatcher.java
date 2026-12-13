package ai.mindconnect.agent.chat.ui.stream;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.ui.endpoint.UiEventSink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Chat UI: the one listener of a chat's stream — hears the chat's session tree and tells a {@link Publisher} each
 * turn to draw, late from the store if nobody watched it begin, and the open questions the pages must show.
 */
public final class ChatSessionTreeWatcher implements AutoCloseable {

    public interface Publisher {

        TurnListener draw(TurnId turn, boolean late);

        void asked(Interruption question);

        void settled(Interruption question);

        void attached(UiEventSink page, List<Interruption> open);

        void redraw();
    }

    private static final Logger log = LoggerFactory.getLogger(ChatSessionTreeWatcher.class);

    private final SessionId chat;
    private final TurnService turnService;
    private final Publisher publisher;
    private final Subscription subscription;
    private final TurnId missed;
    private TurnId drawn;
    private TurnListener drawing;
    private final List<Interruption> shown = new ArrayList<>();

    public ChatSessionTreeWatcher(SessionService sessionService, TurnService turnService, SessionId chat, Publisher publisher) {
        this.chat = chat;
        this.turnService = turnService;
        this.publisher = publisher;
        synchronized (this) {
            this.subscription = sessionService.listen(chat, new SessionListener() {
                @Override
                public void event(TurnEvent event) {
                    heard(event);
                }

                @Override
                public void delta(TurnDelta delta) {
                    heard(delta);
                }

                @Override
                public void waiting(Turn turn) {
                    stoodStill(turn);
                }

                @Override
                public void ended(Turn turn) {
                    over(turn);
                }

                @Override
                public void session(SessionLifecycleEvent event) {
                }
            });
            this.missed = turnService.findUnfinishedTurn(chat).map(Turn::id).orElse(null);
        }
    }

    private synchronized void heard(TurnEvent event) {
        event.as(EventType.MESSAGE_WRITTEN).map(TurnStreamEvent.MessageWritten::message)
                .filter(message -> message.type() == TurnMessage.Type.INTERRUPTION).ifPresent(question -> questionsChanged());
        if (drawing == null && event.sessionId().equals(chat) && !event.ofSubAgent() && !event.endsTurn()) {
            if (event.turnId().filter(this::hasEnded).isPresent()) {
                if (event.is(EventType.MESSAGE_WRITTEN)) {
                    publisher.redraw();
                }
            } else {
                event.turnId().ifPresent(this::begin);
            }
        }
        if (drawing != null) {
            drawing.event(event);
        }
    }

    private synchronized void heard(TurnDelta delta) {
        if (drawing == null && delta.sessionId().equals(chat) && !delta.ofSubAgent() && !hasEnded(delta.turnId())) {
            begin(delta.turnId());
        }
        if (drawing != null) {
            drawing.delta(delta);
        }
    }

    private synchronized void stoodStill(Turn turn) {
        questionsChanged();
        if (turn.id().equals(drawn)) {
            drawing.waiting(turn);
        }
    }

    private synchronized void over(Turn turn) {
        questionsChanged();
        if (turn.id().equals(drawn)) {
            TurnListener ending = drawing;
            drawn = null;
            drawing = null;
            ending.ended(turn);
        } else if (drawing == null) {
            publisher.redraw();
        }
    }

    public synchronized void pageAttached(UiEventSink page) {
        if (drawing == null) {
            turnService.findUnfinishedTurn(chat).ifPresent(turn -> begin(turn.id()));
        }
        publisher.attached(page, drawOpen());
    }

    private void questionsChanged() {
        try {
            drawOpen();
        } catch (RuntimeException e) {
            log.warn("The open questions of chat {} could not be drawn; they are with the next look", chat.value(), e);
        }
    }

    public synchronized List<Interruption> drawOpen() {
        List<Interruption> open = turnService.getOpenInterruptions(chat);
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

    private boolean hasEnded(TurnId turn) {
        return turnService.findTurn(turn).filter(found -> found.status().isFinal()).isPresent();
    }

    private void begin(TurnId turn) {
        drawn = turn;
        drawing = publisher.draw(turn, turn.equals(missed));
    }

    @Override
    public void close() {
        subscription.close();
    }
}
