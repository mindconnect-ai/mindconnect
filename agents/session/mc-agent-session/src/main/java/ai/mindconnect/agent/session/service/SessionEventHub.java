package ai.mindconnect.agent.session.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.channel.Channel;
import ai.mindconnect.channel.ChannelRegistry;

/**
 * Hands what happens in sessions to whoever listens — the turns' events and pieces and the
 * sessions' lifecycle — through channels: one for each tree of sessions, a session with every
 * session under it. The turn workers publish here; the session service and the turn service
 * listen here, and this is the one place that says who hears what: a session's listener its
 * whole tree, a turn's listener that turn and the turns that run under it.
 *
 * <p>A channel numbers what it is given, keeps the newest of it and gives
 * each listener a queue and a thread of its own, so a slow listener costs
 * the turn nothing: it is the listener that falls behind, and one that falls
 * too far behind loses the oldest of what waited for it. A channel nobody
 * listens to is given up after ten idle minutes. The listeners plugins contribute hear every
 * session, on the thread of whoever publishes.
 *
 * <p>What is told lives in this object: a listener in another process hears
 * nothing.
 */
public final class SessionEventHub implements SessionEventPublisher {

    private static final Duration IDLE = Duration.ofMinutes(10);

    /**
     * What travels on a tree's channel, with what a listener is chosen by: the session it is
     * about, the sessions above that one, and the turn it belongs to with the turns that one
     * runs under — none for what is about the session as a whole.
     */
    private sealed interface Carried {

        Session session();

        List<SessionId> sessionsAbove();

        List<TurnId> turns();
    }

    private record Told(Session session, List<SessionId> sessionsAbove, List<TurnId> turns,
                        TurnEvent event) implements Carried { }

    private record Written(Session session, List<SessionId> sessionsAbove, List<TurnId> turns,
                           TurnDelta delta) implements Carried { }

    private record Changed(Session session, List<SessionId> sessionsAbove,
                           SessionLifecycleEvent event) implements Carried {
        @Override public List<TurnId> turns() {
            return List.of();
        }
    }

    /**
     * The listeners plugins contributed, which hear every session.
     *
     * @param sessionListeners   hear the turns and the lifecycle
     * @param lifecycleListeners hear the lifecycle alone
     */
    public record Contributed(Supplier<List<SessionListener>> sessionListeners,
                              Supplier<List<SessionLifecycleListener>> lifecycleListeners) { }

    private final SessionAncestry ancestry;
    private final ScopeSupplier scope;
    private final Contributed contributed;
    private final Function<TurnId, List<TurnId>> turnsAbove;
    private final ChannelRegistry channelRegistry = new ChannelRegistry().withIdleEviction(IDLE);
    /** What each contributed session listener was told of the turns that wait, see {@link TurnListenerFeed}. */
    private final Map<SessionListener, TurnListenerFeed> contributedFeeds = new ConcurrentHashMap<>();

    /**
     * @param sessionStore where a session's parent is looked up
     * @param turnsAbove   a turn with the turns it runs under, nearest first: whom an event a
     *                     plugin publishes for that turn is also for
     */
    public SessionEventHub(SessionStore sessionStore, ScopeSupplier scope, Contributed contributed,
                           Function<TurnId, List<TurnId>> turnsAbove) {
        this.ancestry = new SessionAncestry(sessionStore, scope);
        this.scope = scope;
        this.contributed = contributed;
        this.turnsAbove = turnsAbove;
    }

    /**
     * Hears a session and every session under it from now on: every turn of the tree with its
     * waits and its end, and the lifecycle of its sessions.
     */
    Subscription listen(SessionId sessionId, SessionListener listener) {
        Channel<Carried> channel = streamChannel(ancestry.rootOf(sessionId));
        TurnListenerFeed feed = new TurnListenerFeed(listener, turn -> true);
        return channel.subscribe(channel.lastSeq(), carried -> isUnder(carried, sessionId),
                asSubscriber(carried -> {
                    switch (carried.value()) {
                        case Told told -> feed.event(told.event());
                        case Written written -> feed.delta(written.delta());
                        case Changed changed -> listener.session(changed.event());
                    }
                }))::close;
    }

    /**
     * Something of a turn with its number on the stream of its session tree.
     *
     * @param submittedTurn the turn that was submitted, under which the turn it is of runs;
     *                      {@code null} for an event of no turn
     * @param told          the event or the piece
     */
    public record Numbered<T>(long seq, TurnId submittedTurn, T told) { }

    /**
     * Hears the turns of a session and of every session under it from after {@code afterSeq}:
     * what the stream still keeps is told first, then it goes on as it happens.
     * For a caller that reconnects and names the last number it saw — the
     * numbers are this process's own, which is why the API has none.
     */
    public Subscription replay(SessionId sessionId, long afterSeq, Consumer<Numbered<TurnEvent>> events,
                               Consumer<Numbered<TurnDelta>> deltas) {
        return streamChannel(ancestry.rootOf(sessionId)).subscribe(afterSeq,
                carried -> !(carried instanceof Changed) && isUnder(carried, sessionId),
                asSubscriber(carried -> {
                    List<TurnId> turns = carried.value().turns();
                    TurnId submitted = turns.isEmpty() ? null : turns.get(turns.size() - 1);
                    if (carried.value() instanceof Told told) {
                        events.accept(new Numbered<>(carried.seq(), submitted, told.event()));
                    } else if (carried.value() instanceof Written written) {
                        deltas.accept(new Numbered<>(carried.seq(), submitted, written.delta()));
                    }
                }))::close;
    }

    /**
     * Hears a turn and the turns that run under it — nothing else of its session tree — to the turn's
     * end, where the listener is let go. It begins where the turn was last set going: after the stop
     * it last left — the newest stop the stream still keeps of a turn that runs, the one before for a
     * turn that stands at its newest stop — or, where it left none, at its first event; for a turn
     * that has said nothing yet, from now. So a listener put in place once the turn was set going, or
     * answered, misses nothing of what that set going, though the turn may stand still again by then,
     * and hears nothing the turn said before. What the stream no longer keeps is not told. The turn's
     * own waits and its end are told as such, each after what led to it, on the listener's thread.
     *
     * <p>Only a standstill the stream has no word of — made in another process, or before this one
     * started — is told here, on the caller's thread, from how the turn reads. Where the stream's
     * last word of the turn is no stop, the turn came to its standstill here a moment ago and the
     * event that tells it is on its way.
     *
     * @param standing how the turn stands, read once the listener's place on the stream is fixed: a
     *                 stop that comes later than that is told by its event
     */
    public Subscription follow(SessionId sessionId, TurnId turnId, Supplier<Turn> standing, TurnListener listener) {
        Channel<Carried> channel = streamChannel(ancestry.rootOf(sessionId));
        // Read before what is kept: whatever is said after this number is told, kept or not.
        long after = channel.lastSeq();
        long firstOfTurn = -1;
        long lastStop = -1;
        long stopBefore = -1;
        Turn stopKept = null;
        boolean saidSinceStop = false;
        for (Channel.Event<Carried> kept : channel.buffered()) {
            if (kept.value().turns().contains(turnId)) {
                firstOfTurn = firstOfTurn < 0 ? kept.seq() : firstOfTurn;
                List<Turn> stopped = kept.value() instanceof Told told ? told.event().stoppedTurns() : List.of();
                Optional<Turn> stop = stopped.stream()
                        .filter(candidate -> candidate.id().equals(turnId) && candidate.standsStill()).findFirst();
                if (stop.isPresent()) {
                    stopBefore = lastStop;
                    lastStop = kept.seq();
                    stopKept = stop.get();
                }
                // A stop of the turn or of one under it ends what was said; anything else is on the way to one.
                saidSinceStop = stopped.isEmpty();
            }
        }
        TurnListenerFeed feed = new TurnListenerFeed(listener, turnId::equals);
        Turn turn = standing.get();
        boolean atStopKept = turn.standsStill() && TurnListenerFeed.sameStop(turn, stopKept);
        if (turn.standsStill() && !atStopKept && !saidSinceStop) {
            feed.stoodStill(turn);
            if (turn.status().isFinal()) {
                return () -> { };
            }
        }
        long stopLeft = atStopKept ? stopBefore : lastStop;
        long from = stopLeft >= 0 ? stopLeft : firstOfTurn >= 0 ? firstOfTurn - 1 : after;
        // Closed from the listener's thread at the turn's end, which may come before the place is handed out.
        CompletableFuture<Subscription> place = new CompletableFuture<>();
        Runnable leaveStream = channel.subscribe(from, carried -> carried.turns().contains(turnId),
                asSubscriber(carried -> {
                    if (carried.value() instanceof Told told) {
                        feed.event(told.event());
                        if (told.event().endsTurn() && told.event().turnId().filter(turnId::equals).isPresent()) {
                            place.thenAccept(Subscription::close);
                        }
                    } else if (carried.value() instanceof Written written) {
                        feed.delta(written.delta());
                    }
                }))::close;
        place.complete(() -> {
            feed.close();
            leaveStream.run();
        });
        return place.join();
    }

    /** The number of the newest event on the session's stream. */
    public long lastSeq(SessionId sessionId) {
        return streamChannel(ancestry.rootOf(sessionId)).lastSeq();
    }

    /** The number of the oldest event the session's stream still keeps. */
    public long earliestBufferedSeq(SessionId sessionId) {
        return streamChannel(ancestry.rootOf(sessionId)).earliestBufferedSeq();
    }

    @Override
    public void publish(TurnEvent event) {
        ancestry.find(event.sessionId()).ifPresent(session -> publish(session,
                event.turnId().map(turnsAbove).orElse(List.of()), event));
    }

    /**
     * @param turns the turn the event belongs to and the turns that one runs
     *              under, nearest first; empty for an event of no turn
     */
    public void publish(Session session, List<TurnId> turns, TurnEvent event) {
        contributed.sessionListeners().get().forEach(listener -> contributedFeeds
                .computeIfAbsent(listener, added -> new TurnListenerFeed(added, turn -> true)).event(event));
        streamChannel(ancestry.rootOf(session)).publish(
                new Told(session, ancestry.above(session), List.copyOf(turns), event));
    }

    /** A piece the turn's model writes; {@code turns} as for {@link #publish(Session, List, TurnEvent)}. */
    public void publish(Session session, List<TurnId> turns, TurnDelta delta) {
        contributed.sessionListeners().get().forEach(listener ->
                TurnListenerFeed.tell(() -> listener.delta(delta)));
        streamChannel(ancestry.rootOf(session)).publish(
                new Written(session, ancestry.above(session), List.copyOf(turns), delta));
    }

    @Override
    public void publish(SessionLifecycleEvent event) {
        contributed.sessionListeners().get().forEach(listener ->
                TurnListenerFeed.tell(() -> listener.session(event)));
        contributed.lifecycleListeners().get().forEach(listener ->
                TurnListenerFeed.tell(() -> listener.session(event)));
        ancestry.find(event.sessionId()).ifPresent(session -> streamChannel(ancestry.rootOf(session))
                .publish(new Changed(session, ancestry.above(session), event)));
    }

    /** Whether it is about this session or a session under it. */
    private static boolean isUnder(Carried carried, SessionId sessionId) {
        return carried.session().id().equals(sessionId) || carried.sessionsAbove().contains(sessionId);
    }

    /** Runs what a listener is told as whoever subscribed, on the listener's own thread. */
    private Consumer<Channel.Event<Carried>> asSubscriber(Consumer<Channel.Event<Carried>> told) {
        Scope subscriber = scope.get();
        return carried -> scope.runIn(subscriber, () -> TurnListenerFeed.tell(() -> told.accept(carried)));
    }

    /** Lets go of what is kept for a session that is gone, in the namespace current now. */
    public void forget(Session session) {
        ancestry.forget(session);
    }

    /** Keyed by the namespace: the same session id elsewhere is another session. */
    private Channel<Carried> streamChannel(SessionId root) {
        return channelRegistry.channel("stream/" + scope.namespace().value() + "/" + root.value());
    }
}
