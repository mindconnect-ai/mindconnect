package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.loop.domain.TurnFailure;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnFollow;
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
 * <p>While it follows such a turn it offers nothing; otherwise each event that belongs to a turn of
 * the chat itself is offered to {@code onTurn}, which decides whether somebody already draws that
 * turn. A page that attaches while such a turn runs is offered to {@code onAttach}, so it need not
 * wait for the turn's next event to see it. The follow hears the turn from its beginning, the event
 * it was offered by included.
 */
public final class TurnWatch implements AutoCloseable {

    private final SessionId chat;
    private final TurnService turnService;
    private final BiConsumer<TurnWatch, SessionEvent> onTurn;
    private final Consumer<TurnWatch> onAttach;
    /** The turn followed now; null while none is. */
    private volatile TurnId followed;
    private final Subscription subscription;

    public TurnWatch(SessionService sessionService, TurnService turnService, SessionId chat,
                     BiConsumer<TurnWatch, SessionEvent> onTurn, Consumer<TurnWatch> onAttach) {
        this.chat = chat;
        this.turnService = turnService;
        this.onTurn = onTurn;
        this.onAttach = onAttach;
        this.subscription = sessionService.subscribeIncludingChildSessions(chat, this::heard);
    }

    private void heard(SessionEvent event) {
        if (followed == null && event.sessionId().equals(chat) && !event.ofSubAgent() && event.turnId().isPresent()
                && !event.endsTurn()) {
            onTurn.accept(this, event);
        }
    }

    public SessionId chat() {
        return chat;
    }

    /** A page attached to the chat's stream: unless a turn is followed already, {@code onAttach} looks for one. */
    public void pageAttached() {
        if (followed == null) {
            onAttach.accept(this);
        }
    }

    /**
     * Hands the turn's events, from its beginning or where it last stood still, to {@code live}
     * until the turn's first standstill ({@link TurnService#follow}).
     *
     * @return the turn's answer, see {@link #answerOf}
     */
    public CompletableFuture<String> follow(TurnId turn, SessionEventListener live) {
        try {
            followed = turn;
            TurnFollow follow = turnService.follow(turn, live);
            follow.standstill().whenComplete((stood, failure) -> {
                follow.close();
                followed = null;
            });
            return follow.standstill().thenApply(TurnWatch::answerOf);
        } catch (RuntimeException e) {
            followed = null;
            return CompletableFuture.failedFuture(e);
        }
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
    }
}
