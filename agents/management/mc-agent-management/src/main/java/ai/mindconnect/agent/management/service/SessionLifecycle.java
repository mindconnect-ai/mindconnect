package ai.mindconnect.agent.management.service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.StoredMessage;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.out.SessionCleanup;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.channel.ChannelRegistry;

/**
 * What a list of a user's sessions lives on: it hears the lifecycle of every session of the
 * installation and, for a session that stands under no other, keeps the status it is told in the
 * session's metadata — so a list reads it without asking every session's turns — and tells the
 * session's user. A session beneath another keeps none and is told to nobody here: the session at
 * the top shows what goes on in its tree.
 *
 * <p>What the management itself does to a session is said through the runtime's publisher and
 * heard here like anything else, so a user is told once, whoever opened, renamed or deleted.
 *
 * <p>A user's listeners hear the user's sessions of the namespace they listen in from now on, each on
 * a thread of its own and in the scope of whoever listens, so a slow one costs whoever reports
 * nothing. What is told lives in this object: a listener in another process hears nothing.
 */
public final class SessionLifecycle implements SessionLifecycleListener {

    private final SessionRepository sessionRepository;
    private final ScopeSupplier scope;
    private final Function<SessionId, Optional<Turn>> unfinishedTurn;
    private final Function<SessionId, SessionStatus> status;
    private final SessionEventPublisher publisher;
    private final List<SessionCleanup> cleanups;
    /** A channel for each namespace and user someone listens to; gone with its last listener. */
    private final ChannelRegistry channelRegistry = new ChannelRegistry();

    /**
     * @param scope          where an event is told: the namespace current where it is said
     * @param unfinishedTurn the turn of a session that has not ended, if there is one
     * @param status         where a session and every session beneath it stand right now, as the
     *                       runtime's turn service reads it
     * @param publisher      the runtime's, which reaches whoever listens to a session's tree and
     *                       every contributed listener, this one included
     * @param cleanups       told before a session is deleted and once it is gone
     */
    public SessionLifecycle(SessionRepository sessionRepository, ScopeSupplier scope,
                            Function<SessionId, Optional<Turn>> unfinishedTurn, Function<SessionId, SessionStatus> status,
                            SessionEventPublisher publisher, List<SessionCleanup> cleanups) {
        this.sessionRepository = sessionRepository;
        this.scope = scope;
        this.unfinishedTurn = unfinishedTurn;
        this.status = status;
        this.publisher = publisher;
        this.cleanups = List.copyOf(cleanups);
    }

    /** Says that the management opened this session, whoever it stands under. */
    void opened(Session session) {
        publisher.publish(new SessionLifecycleEvent.Opened(session));
    }

    void renamed(SessionId sessionId, String title) {
        publisher.publish(new SessionLifecycleEvent.Renamed(sessionId, title));
    }

    /** Has what works in the session and in those under it stopped, while they are still there. */
    void stop(Session session) {
        cleanups.forEach(cleanup -> cleanup.onDeleting(session));
    }

    /** Said while the session is still there: once it is gone, nobody finds whose it was. */
    void deleting(SessionId sessionId) {
        publisher.publish(new SessionLifecycleEvent.Deleted(sessionId));
    }

    /** Tells every cleanup that the session is gone, once nothing of it is stored any more. */
    void deleted(Session session) {
        cleanups.forEach(cleanup -> cleanup.onDeleted(session));
    }

    Optional<Turn> unfinishedTurn(SessionId sessionId) {
        return unfinishedTurn.apply(sessionId);
    }

    /**
     * Keeps what the session's turn that has not ended wrote from being deleted from under it: the
     * turn reads its messages again at every step, and a call of it that asks waits on the question
     * it stored. Whoever wants those messages gone stops the turn first.
     *
     * @param written the session's messages as its store keeps them
     * @throws IllegalStateException if a message whose sequence lies between {@code from} and
     *                               {@code to}, both included, was written by that turn
     */
    void refuseDeleting(SessionId sessionId, List<StoredMessage> written, long from, long to) {
        unfinishedTurn(sessionId).ifPresent(turn -> {
            if (written.stream().anyMatch(stored -> stored.sequence() >= from && stored.sequence() <= to
                    && turn.id().equals(stored.message().turnId()))) {
                throw new IllegalStateException("Turn " + turn.id().value() + " of session " + sessionId.value()
                        + " has not ended: stop it before deleting what it wrote");
            }
        });
    }

    /** What goes on in the session and the sessions beneath it right now. */
    SessionStatus status(SessionId sessionId) {
        return status.apply(sessionId);
    }

    /** The status the session's metadata keeps: {@link SessionStatus#IDLE} where none is kept. */
    static SessionStatus storedStatus(Session session) {
        if (session.metadata().get(ManagedSession.STATUS) instanceof String stored) {
            for (SessionStatus status : SessionStatus.values()) {
                if (status.name().equals(stored)) {
                    return status;
                }
            }
        }
        return SessionStatus.IDLE;
    }

    /**
     * Reads the session's status anew and, for a session at the top of its tree, puts right what
     * is kept: after a crash the metadata may still say what nothing will tell otherwise any more.
     *
     * @return the session's status now
     */
    SessionStatus refresh(Session session) {
        SessionStatus now = status(session.id());
        keep(session, now);
        return now;
    }

    /** The user's sessions in the current namespace, told in the current scope: that of whoever listens. */
    Subscription listen(UserId user, SessionLifecycleListener listener) {
        Scope listening = scope.get();
        String channelId = channelId(listening.namespace(), user);
        Subscription subscribed;
        synchronized (channelRegistry) {
            var channel = channelRegistry.<SessionLifecycleEvent>channel(channelId);
            subscribed = channel.subscribe(channel.lastSeq(),
                    event -> scope.runIn(listening, () -> listener.onEvent(event.value())))::close;
        }
        AtomicBoolean open = new AtomicBoolean(true);
        return () -> {
            if (open.compareAndSet(true, false)) {
                subscribed.close();
                synchronized (channelRegistry) {
                    channelRegistry.find(channelId).filter(channel -> channel.subscriberCount() == 0)
                            .ifPresent(channel -> channelRegistry.remove(channelId));
                }
            }
        };
    }

    /** Whether someone listens to the user in the namespace; for a test. */
    boolean hasListeners(Namespace namespace, UserId user) {
        return channelRegistry.find(channelId(namespace, user)).isPresent();
    }

    private static String channelId(Namespace namespace, UserId user) {
        return namespace.value() + "/" + user.value();
    }

    @Override
    public void onEvent(SessionLifecycleEvent event) {
        switch (event) {
            case SessionLifecycleEvent.Opened opened -> tell(opened.session(), event);
            case SessionLifecycleEvent.StatusChanged changed -> sessionRepository.findById(changed.sessionId())
                    .ifPresent(session -> keep(session, changed.status()));
            case SessionLifecycleEvent.Renamed renamed -> sessionRepository.findById(renamed.sessionId())
                    .ifPresent(session -> tell(session, event));
            case SessionLifecycleEvent.Deleted deleted -> sessionRepository.findById(deleted.sessionId())
                    .ifPresent(session -> tell(session, event));
        }
    }

    /**
     * Keeps the status of a session at the top of its tree where it is not what is kept, and tells
     * the session's user that it changed. A status told and one read anew may arrive at once: the
     * user is told by whoever changes what is kept, so once.
     */
    private void keep(Session session, SessionStatus status) {
        if (session.parentId().isPresent() || status == storedStatus(session)) {
            return;
        }
        AtomicBoolean kept = new AtomicBoolean();
        sessionRepository.update(session.id(), stored -> {
            if (storedStatus(stored) == status) {
                return stored;
            }
            kept.set(true);
            return status == SessionStatus.IDLE
                    ? stored.withoutMetadata(ManagedSession.STATUS)
                    : stored.withMetadata(ManagedSession.STATUS, status.name());
        });
        if (kept.get()) {
            tell(session, new SessionLifecycleEvent.StatusChanged(session.id(), status));
        }
    }

    /**
     * Tells the user of a session at the top of its tree, where they listen in the session's namespace —
     * the one current while it is said; nobody, for a session nobody owns.
     */
    private void tell(Session session, SessionLifecycleEvent event) {
        if (session.parentId().isEmpty() && session.userId() != null) {
            channelRegistry.<SessionLifecycleEvent>find(channelId(scope.namespace(), session.userId()))
                    .ifPresent(channel -> channel.publish(event));
        }
    }
}
