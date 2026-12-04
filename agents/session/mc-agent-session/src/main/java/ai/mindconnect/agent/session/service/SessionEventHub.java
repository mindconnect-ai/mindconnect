package ai.mindconnect.agent.session.service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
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
 * nothing, and closing the hub lets go of every listener that still has its place.
 */
public final class SessionEventHub implements SessionEventPublisher, AutoCloseable {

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
    /** The places listeners hold, each until it is closed: what {@link #close} lets go. */
    private final Set<Subscription> listening = ConcurrentHashMap.newKeySet();

    /** A listener's place the hub knows of until it is closed. */
    private final class Place implements Subscription {

        private final Subscription onStream;

        Place(Subscription onStream) {
            this.onStream = onStream;
            listening.add(this);
        }

        @Override
        public void close() {
            listening.remove(this);
            onStream.close();
        }
    }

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
        return new Place(channel.subscribe(channel.lastSeq(), carried -> isUnder(carried, sessionId),
                asSubscriber(carried -> {
                    switch (carried.value()) {
                        case Told told -> feed.event(told.event());
                        case Written written -> feed.delta(written.delta());
                        case Changed changed -> listener.session(changed.event());
                    }
                }))::close);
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
        return new Place(streamChannel(ancestry.rootOf(sessionId)).subscribe(afterSeq,
                carried -> !(carried instanceof Changed) && isUnder(carried, sessionId),
                asSubscriber(carried -> {
                    List<TurnId> turns = carried.value().turns();
                    TurnId submitted = turns.isEmpty() ? null : turns.get(turns.size() - 1);
                    if (carried.value() instanceof Told told) {
                        events.accept(new Numbered<>(carried.seq(), submitted, told.event()));
                    } else if (carried.value() instanceof Written written) {
                        deltas.accept(new Numbered<>(carried.seq(), submitted, written.delta()));
                    }
                }))::close);
    }

    /**
     * Hears a turn and the turns that run under it — nothing else of its session tree — from now to
     * the turn's end, where the listener is let go; the turn's own waits and its end are told as
     * such. For whoever sets the turn going, before it does: nothing the turn says then is missed,
     * and nothing is told that was said before. The listener is told its turn and its place first,
     * on the caller's thread.
     *
     * @return the listener's place: closing it lets go of the listener before the turn's end
     */
    public Subscription follow(SessionId sessionId, TurnId turnId, TurnListener listener) {
        Channel<Carried> channel = streamChannel(ancestry.rootOf(sessionId));
        TurnListenerFeed feed = new TurnListenerFeed(listener, turnId::equals);
        AtomicReference<Subscription> onStream = new AtomicReference<>(() -> { });
        Subscription place = new Place(() -> {
            feed.close();
            onStream.get().close();
        });
        TurnListenerFeed.tell(() -> listener.listening(turnId, place));
        onStream.set(channel.subscribe(channel.lastSeq(), carried -> carried.turns().contains(turnId),
                asSubscriber(carried -> {
                    if (carried.value() instanceof Told told) {
                        feed.event(told.event());
                        if (told.event().endsTurn() && told.event().turnId().filter(turnId::equals).isPresent()) {
                            place.close();
                        }
                    } else if (carried.value() instanceof Written written) {
                        feed.delta(written.delta());
                    }
                }))::close);
        if (feed.closed()) {
            place.close();      // closed while its place on the stream was being taken
        }
        return place;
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

    /** Lets go of every listener that still has its place: none of them hears anything more. */
    @Override
    public void close() {
        List.copyOf(listening).forEach(Subscription::close);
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
