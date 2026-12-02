package ai.mindconnect.agent.session.port.in;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.session.domain.EventType;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionEvent;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnId;
import ai.mindconnect.agent.session.domain.TurnRequest;

/**
 * {@link SubscribedStart} on a session and a turn service, for a runtime and for a program that
 * holds only the services: its {@code follow} is the one way a turn is followed, which the blocking
 * calls of a runtime wait on too. Closing it lets go of every listener it still holds and fails the
 * futures that have not completed.
 */
public final class SubscribedStarter implements SubscribedStart, AutoCloseable {

    private final SessionService sessionService;
    private final TurnService turnService;
    private final Set<Subscription> held = ConcurrentHashMap.newKeySet();
    private final Set<Following> following = ConcurrentHashMap.newKeySet();
    private volatile boolean closed;

    public SubscribedStarter(SessionService sessionService, TurnService turnService) {
        this.sessionService = sessionService;
        this.turnService = turnService;
    }

    @Override
    public SubscribedSession openSession(SessionSpec spec, SessionEventListener listener) {
        refuseWhenClosed();
        Session session = sessionService.open(spec);
        Subscription subscribed = sessionService.subscribeIncludingChildSessions(session.id(), listener);
        Subscription released = new Subscription() {
            @Override
            public void close() {
                held.remove(this);
                subscribed.close();
            }
        };
        held.add(released);
        return new SubscribedSession(session, released);
    }

    @Override
    public CompletableFuture<Turn> submit(SessionId sessionId, List<ContentPart> content, SessionEventListener listener) {
        return follow(sessionId, new Following(listener, false), true, subscribing(sessionId),
                () -> Optional.of(turnService.submit(new TurnRequest(sessionId, content, Map.of())))).orElseThrow();
    }

    @Override
    public CompletableFuture<Turn> submitAnswer(TurnId turnId, List<InterruptionAnswer> answers,
                                                SessionEventListener listener) {
        SessionId sessionId = sessionOf(turnId);
        return follow(sessionId, new Following(listener, false), !answers.isEmpty(), subscribing(sessionId), () -> {
            turnService.resume(turnId, answers);
            return Optional.of(turnId);
        }).orElseThrow();
    }

    /**
     * What {@link #submit} and {@link #submitAnswer} do, for whatever sets the turn going: subscribes
     * {@code listener} to the session and every session beneath it, runs {@code starting} and
     * follows the turn it names — one of the session's, or of a session beneath it. What
     * {@code starting} throws is thrown here, the listener let go.
     *
     * @param starting sets the turn going and names it; empty when it set nothing going
     * @return completes at the turn's first standstill; empty, the listener let go, when
     *         {@code starting} set nothing going
     */
    public Optional<CompletableFuture<Turn>> follow(SessionId sessionId, SessionEventListener listener,
                                                    Supplier<Optional<TurnId>> starting) {
        return follow(sessionId, new Following(listener, false), true, subscribing(sessionId), starting);
    }

    /**
     * As {@link #follow(SessionId, SessionEventListener, Supplier)}, through every wait to the turn's
     * end: for a host that keeps one connection open while the turn waits for an answer, which
     * whoever answers delivers on another way. The listener stays subscribed until the turn has
     * ended, so the host lets go of a connection that closes before with {@code cancel} on the future.
     *
     * @return completes once the turn has ended; empty, the listener let go, when {@code starting}
     *         set nothing going
     */
    public Optional<CompletableFuture<Turn>> followToEnd(SessionId sessionId, SessionEventListener listener,
                                                         Supplier<Optional<TurnId>> starting) {
        return follow(sessionId, new Following(listener, true), true, subscribing(sessionId), starting);
    }

    /**
     * As {@link #follow(SessionId, SessionEventListener, Supplier)}, for a turn already under way
     * that nothing sets going here: its events from now on go to {@code listener}.
     *
     * @return completes at the turn's next standstill — at once for a turn that stands still already
     * @throws IllegalArgumentException if there is no such turn
     */
    public CompletableFuture<Turn> follow(TurnId turnId, SessionEventListener listener) {
        SessionId sessionId = sessionOf(turnId);
        return follow(sessionId, new Following(listener, false), false, subscribing(sessionId),
                () -> Optional.of(turnId)).orElseThrow();
    }

    /**
     * As {@link #follow(TurnId, SessionEventListener)}, for a host that hears the session tree itself
     * and heard the turn by one of its events: {@code hearing} hooks the follow onto what the host
     * hears and returns how to unhook it, so what the turn says after the event the host heard it
     * by comes to the follow with no gap between the host's subscription and one of its own.
     */
    public CompletableFuture<Turn> follow(TurnId turnId, SessionEventListener listener,
                                          Function<SessionEventListener, Subscription> hearing) {
        return follow(sessionOf(turnId), new Following(listener, false), false, hearing,
                () -> Optional.of(turnId)).orElseThrow();
    }

    private Function<SessionEventListener, Subscription> subscribing(SessionId sessionId) {
        return followed -> sessionService.subscribeIncludingChildSessions(sessionId, followed);
    }

    private SessionId sessionOf(TurnId turnId) {
        return turnService.find(turnId).map(Turn::sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no turn " + turnId.value()));
    }

    private Optional<CompletableFuture<Turn>> follow(SessionId sessionId, Following followed, boolean setsGoing,
                                                     Function<SessionEventListener, Subscription> hearing,
                                                     Supplier<Optional<TurnId>> starting) {
        refuseWhenClosed();
        followed.subscription = hearing.apply(followed);
        following.add(followed);
        Optional<TurnId> turnId;
        try {
            turnId = starting.get();
        } catch (RuntimeException e) {
            followed.started.complete(null);
            followed.release();
            throw e;
        }
        turnId.ifPresent(own -> followed.seenStopping = seenStopping(own));
        followed.started.complete(turnId.orElse(null));
        if (turnId.isEmpty()) {
            followed.release();
            return Optional.empty();
        }
        if (!setsGoing) {
            // Nothing was set going, so no event may come: a turn that stands still already is told now.
            turnService.find(turnId.get()).filter(followed::isOver).ifPresent(followed::standStill);
        }
        // A host that drops the wait lets go of the listener.
        followed.stopped.whenComplete((turn, failure) -> {
            if (followed.stopped.isCancelled()) {
                followed.release();
            }
        });
        return Optional.of(followed.stopped);
    }

    /** The turn service's wait for the turn, which outlasts the queue forgetting it; failed for a turn gone already. */
    private CompletableFuture<Turn> seenStopping(TurnId turnId) {
        try {
            return turnService.whenStopped(turnId);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(new IllegalStateException(
                    "The turn " + turnId.value() + " was forgotten under the task queue's retention before it was read", e));
        }
    }

    private void refuseWhenClosed() {
        if (closed) {
            throw new IllegalStateException("The runtime is closed");
        }
    }

    @Override
    public void close() {
        closed = true;
        List.copyOf(held).forEach(Subscription::close);
        for (Following followed : List.copyOf(following)) {
            followed.stopped.completeExceptionally(new IllegalStateException("The runtime was closed"));
            followed.release();
        }
    }

    /** One listener on one turn: hands every event on, then decides on the stream's thread whether the turn stopped. */
    private final class Following implements SessionEventListener {

        private final SessionEventListener listener;
        /** Followed through every wait to the end, not only to the first standstill. */
        private final boolean toTheEnd;
        /** The turn followed, once {@code starting} named it; {@code null} when it named none or threw. */
        private final CompletableFuture<TurnId> started = new CompletableFuture<>();
        private final CompletableFuture<Turn> stopped = new CompletableFuture<>();
        private final AtomicBoolean over = new AtomicBoolean();
        private volatile Subscription subscription;
        /** The turn service's wait for the turn: what it saw stop, where the queue forgot the turn before it was read. */
        private volatile CompletableFuture<Turn> seenStopping;

        Following(SessionEventListener listener, boolean toTheEnd) {
            this.listener = listener;
            this.toTheEnd = toTheEnd;
        }

        boolean isOver(Turn turn) {
            return toTheEnd ? turn.status().isFinal() : turn.standsStill();
        }

        @Override
        public void onEvent(SessionEvent event) {
            // Waits while the turn is set going: an event heard before its id is known is not lost.
            TurnId own = started.join();
            if (own == null || over.get()) {
                return;
            }
            try {
                listener.onEvent(event);
            } catch (RuntimeException e) {
                // As for any listener: one that throws loses its event, the turn goes on.
            }
            boolean ofOwn = event.turnId().filter(own::equals).isPresent();
            if (toTheEnd && ofOwn && !event.is(EventType.WAITING) && heardOnlyAWait()) {
                // The turn goes on after a wait: its end is heard by a wait of its own, in place before it.
                seenStopping = seenStopping(own);
            }
            if (event.endsTurn() && ofOwn) {
                Optional<Turn> ended = turnService.find(own);
                if (ended.isPresent() && ended.get().status().isFinal()) {
                    standStill(ended.get());
                } else {
                    // The stop heard, not a lookup now: the queue may forget the turn before one could read it.
                    seenStopping.whenComplete((seen, failure) -> {
                        if (failure != null) {
                            stopped.completeExceptionally(failure);
                        } else if (isOver(seen)) {
                            standStill(seen);
                        } else {
                            stopped.completeExceptionally(new IllegalStateException("The turn " + own.value()
                                    + " was forgotten under the task queue's retention before its end was read"));
                        }
                    });
                }
                release();
            } else if (!toTheEnd && event.is(EventType.WAITING) && !stopped.isDone()) {
                // Something in the tree asks: a standstill only where this turn waits for the answer too.
                turnService.find(own).filter(Turn::waitsForAnswer).ifPresent(this::standStill);
            }
        }

        /** Whether the stop heard so far is a wait for an answer, which a follow to the end goes on through. */
        private boolean heardOnlyAWait() {
            CompletableFuture<Turn> wait = seenStopping;
            return wait != null && wait.isDone() && !wait.isCompletedExceptionally() && !wait.join().status().isFinal();
        }

        /** The follow is over at the first standstill: a turn nobody answers keeps no subscription open. */
        void standStill(Turn turn) {
            over.set(true);
            stopped.complete(turn);
            release();
        }

        void release() {
            over.set(true);
            CompletableFuture<Turn> wait = seenStopping;
            if (wait != null && stopped.isDone()) {
                wait.cancel(false);
            }
            following.remove(this);
            Subscription subscribed = subscription;
            if (subscribed != null) {
                subscribed.close();
            }
        }
    }
}
