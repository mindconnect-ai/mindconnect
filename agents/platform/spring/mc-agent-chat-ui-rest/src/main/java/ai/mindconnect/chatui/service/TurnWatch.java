package ai.mindconnect.chatui.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.port.in.SessionEventListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Hears one chat session for as long as a page listens to it, so that a turn no request of the chat
 * started — the server's own, such as the report of a sub-agent that ran in the background — can be
 * drawn as it runs. Kept by {@link SessionStreams}, one per chat session.
 *
 * <p>While it follows such a turn every event goes to the follower; otherwise each event that belongs
 * to a turn of the chat itself is offered to {@code onTurn}, which decides whether somebody already
 * draws that turn. A page that attaches while such a turn runs is offered to {@code onAttach}, so it
 * need not wait for the turn's next event to see it.
 */
public final class TurnWatch implements AutoCloseable {

    private final SessionId chat;
    private final BiConsumer<TurnWatch, SessionEvent> onTurn;
    private final Consumer<TurnWatch> onAttach;
    private final Subscription subscription;
    /** Set and cleared on the subscription's own thread, read there too. */
    private volatile SessionEventListener follower;

    public TurnWatch(SessionService sessionService, SessionId chat, BiConsumer<TurnWatch, SessionEvent> onTurn,
                     Consumer<TurnWatch> onAttach) {
        this.chat = chat;
        this.onTurn = onTurn;
        this.onAttach = onAttach;
        this.subscription = sessionService.subscribeIncludingChildSessions(chat, this::heard);
    }

    private void heard(SessionEvent event) {
        SessionEventListener current = follower;
        if (current != null) {
            current.onEvent(event);
        } else if (event.sessionId().equals(chat) && !event.ofSubAgent() && event.turnId().isPresent()
                && !event.endsTurn()) {
            onTurn.accept(this, event);
        }
    }

    public SessionId chat() {
        return chat;
    }

    /** A page attached to the chat's stream: unless a turn is followed already, {@code onAttach} looks for one. */
    public void pageAttached() {
        if (follower == null) onAttach.accept(this);
    }

    /**
     * Hands {@code first} and every event after it to {@code live} until {@code turn} ends.
     *
     * @param first the event the turn was heard by; null for a turn found running, which is followed
     *              from its next event on
     * @return the turn's answer; failed when the turn failed or was cancelled
     */
    public CompletableFuture<String> follow(TurnId turn, SessionEvent first, SessionEventListener live) {
        CompletableFuture<String> answer = new CompletableFuture<>();
        follower = event -> {
            try {
                live.onEvent(event);
            } finally {
                if (event.turnId().filter(turn::equals).isPresent() && settle(answer, event)) follower = null;
            }
        };
        if (first != null) follower.onEvent(first);
        return answer;
    }

    /**
     * Completes {@code answer} when {@code event} ends its turn, as the chat reads an end.
     *
     * @return whether the turn is over
     */
    public static boolean settle(CompletableFuture<String> answer, SessionEvent event) {
        switch (event.event()) {
            case SessionStreamEvent.Done done -> answer.complete(done.text() == null ? "" : done.text());
            // A turn that dies does not end itself; its stream says how it broke off.
            case SessionStreamEvent.Cancelled cancelled ->
                    answer.completeExceptionally(new CancellationException("The turn was cancelled"));
            // The failure's own words: the chat's notice says that the turn failed.
            case SessionStreamEvent.Failed failed -> answer.completeExceptionally(new IllegalStateException(failed.message()));
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public void close() {
        subscription.close();
    }
}
