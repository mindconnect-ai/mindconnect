package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.SubscribedStarter;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnService;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Hears one chat session for as long as a page listens to it, so that a turn no request of the chat
 * started — the server's own, such as the report of a sub-agent that ran in the background — can be
 * drawn as it runs. Kept by {@link SessionStreams}, one per chat session.
 *
 * <p>While it follows such a turn the follow hands its events on; otherwise each event that belongs
 * to a turn of the chat itself is offered to {@code onTurn}, which decides whether somebody already
 * draws that turn. A page that attaches while such a turn runs is offered to {@code onAttach}, so it
 * need not wait for the turn's next event to see it.
 *
 * <p>A follow is hooked onto the watch's own subscription rather than subscribing anew, and the watch
 * hands on no event while a follow is being hooked on: what the turn says between the event it was
 * heard by, or the look a page that attached took, and the start of the follow reaches the follow.
 */
public final class TurnWatch implements AutoCloseable {

    private final SessionId chat;
    private final SubscribedStarter starter;
    private final BiConsumer<TurnWatch, SessionEvent> onTurn;
    private final Consumer<TurnWatch> onAttach;
    /** Held while an event is handed on and while a turn is looked for and followed, so none falls between. */
    private final Object handing = new Object();
    /** Where the watch's events go while it follows a turn; null while it follows none. */
    private SessionEventListener follower;
    private final Subscription subscription;

    public TurnWatch(SessionService sessionService, TurnService turnService, SessionId chat,
                     BiConsumer<TurnWatch, SessionEvent> onTurn, Consumer<TurnWatch> onAttach) {
        this.chat = chat;
        this.starter = new SubscribedStarter(sessionService, turnService);
        this.onTurn = onTurn;
        this.onAttach = onAttach;
        this.subscription = sessionService.subscribeIncludingChildSessions(chat, this::heard);
    }

    private void heard(SessionEvent event) {
        synchronized (handing) {
            if (follower != null) {
                follower.onEvent(event);
            } else if (event.sessionId().equals(chat) && !event.ofSubAgent() && event.turnId().isPresent()
                    && !event.endsTurn()) {
                onTurn.accept(this, event);
            }
        }
    }

    public SessionId chat() {
        return chat;
    }

    /** A page attached to the chat's stream: unless a turn is followed already, {@code onAttach} looks for one. */
    public void pageAttached() {
        synchronized (handing) {
            if (follower == null) onAttach.accept(this);
        }
    }

    /**
     * Hands {@code first} and the turn's further events to {@code live} until the turn's first
     * standstill, as {@link SubscribedStarter#follow(TurnId, SessionEventListener)} follows it.
     *
     * @param first the event the turn was heard by; null for a turn found running
     * @return the turn's answer, see {@link #answerOf}
     */
    public CompletableFuture<String> follow(TurnId turn, SessionEvent first, SessionEventListener live) {
        synchronized (handing) {
            try {
                if (first != null) live.onEvent(first);
                return starter.follow(turn, live, this::hook).thenApply(TurnWatch::answerOf);
            } catch (RuntimeException e) {
                return CompletableFuture.failedFuture(e);
            }
        }
    }

    private Subscription hook(SessionEventListener following) {
        synchronized (handing) {
            follower = following;
        }
        return () -> {
            synchronized (handing) {
                if (follower == following) follower = null;
            }
        };
    }

    /**
     * The answer of a turn that stands still, as the chat reads it: its text, empty while it waits
     * for an answer.
     *
     * @throws CancellationException for a cancelled turn
     * @throws IllegalStateException with the failure's own words for a failed one
     */
    public static String answerOf(Turn turn) {
        if (turn.waitsForAnswer()) {
            return "";
        }
        return switch (turn.status()) {
            case CANCELLED -> throw new CancellationException("The turn was cancelled");
            // The failure's own words: the chat's notice says that the turn failed.
            case FAILED -> throw new IllegalStateException(
                    turn.failure().map(TurnFailure::message).orElse("The turn failed"));
            default -> turn.text();
        };
    }

    @Override
    public void close() {
        subscription.close();
        starter.close();
    }
}
