package ai.mindconnect.agent.management;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.api.domain.ManagedSession;
import ai.mindconnect.agent.management.api.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.management.api.port.out.SessionLifecycleListener;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.session.api.domain.SessionEvent;
import ai.mindconnect.agent.loop.domain.Interruption;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.session.api.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.api.domain.Turn;
import ai.mindconnect.agent.session.api.domain.TurnId;
import ai.mindconnect.agent.session.api.domain.TurnRequest;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.channel.ChannelRegistry;

/**
 * What goes on in the sessions of an installation, as far as a list of
 * sessions is concerned: which are busy, which wait for an approval or an
 * answer, which were opened, renamed or deleted. It hears every session's
 * stream — contributed to the runtime as a listener — and tells each user of
 * their own sessions.
 *
 * <p>A session's status is found by one rule, here and nowhere else: what
 * waits for an answer in its tree, else its turn. It is found anew when
 * something in the tree begins, asks, is answered or ends, and kept in the
 * metadata of the session at the top when it changes, so a list reads it
 * without asking every session's turns.
 *
 * <p>A user's listeners hear from now on, each on a thread of its own, so a
 * slow one costs the turn that reports nothing. What is told lives in this
 * object: a listener in another process hears nothing.
 */
public final class SessionLifecycle implements SessionEventListener {

    /** The kind of the event the title capability tells a found title with; its details name the {@code title}. */
    private static final String TITLE_FOUND = "session.title";
    private static final Duration IDLE = Duration.ofMinutes(10);

    private final SessionRepository sessions;
    private final Function<SessionId, Optional<Turn>> runningTurn;
    private final Function<SessionId, List<Interruption>> openInterruptions;
    private final Function<TurnRequest, TurnId> submit;
    private final ChannelRegistry channels = new ChannelRegistry().withIdleEviction(IDLE);

    /**
     * @param runningTurn       the turn of a session that has not ended, if there is one
     * @param openInterruptions what waits for an answer in a session and every session beneath it
     * @param submit            starts a turn in a session, as the runtime's turn service does
     */
    public SessionLifecycle(SessionRepository sessions, Function<SessionId, Optional<Turn>> runningTurn,
                            Function<SessionId, List<Interruption>> openInterruptions,
                            Function<TurnRequest, TurnId> submit) {
        this.sessions = sessions;
        this.runningTurn = runningTurn;
        this.openInterruptions = openInterruptions;
        this.submit = submit;
    }

    /** Starts the turn; its beginning is heard like any other's. */
    TurnId submit(TurnRequest request) {
        return submit.apply(request);
    }

    /** The turn of the session that has not ended, if there is one. */
    Optional<Turn> runningTurn(SessionId sessionId) {
        return runningTurn.apply(sessionId);
    }

    /**
     * What goes on in the session and the sessions beneath it right now: an approval that waits
     * comes first, then any other question, then whether its turn runs.
     */
    ManagedSession.Status statusOf(SessionId sessionId) {
        List<Interruption> open = openInterruptions.apply(sessionId);
        if (open.stream().anyMatch(asked -> Interruption.TOOL_APPROVAL.equals(asked.kind()))) {
            return ManagedSession.Status.NEEDS_APPROVAL;
        }
        if (!open.isEmpty()) {
            return ManagedSession.Status.NEEDS_INPUT;
        }
        return runningTurn.apply(sessionId).map(turn -> switch (turn.status()) {
            case QUEUED, RUNNING, WAITING, INTERRUPTED -> ManagedSession.Status.BUSY;
            case COMPLETED, INCOMPLETE, CANCELLED, FAILED -> ManagedSession.Status.IDLE;
        }).orElse(ManagedSession.Status.IDLE);
    }

    /** The status the session's metadata keeps: {@link ManagedSession.Status#IDLE} where none is kept. */
    static ManagedSession.Status storedStatus(Session session) {
        if (session.metadata().get(ManagedSession.STATUS) instanceof String stored) {
            for (ManagedSession.Status status : ManagedSession.Status.values()) {
                if (status.name().equals(stored)) {
                    return status;
                }
            }
        }
        return ManagedSession.Status.IDLE;
    }

    /**
     * Finds the status of a session at the top of its tree anew and, where it is not what is
     * kept, keeps it and tells the session's user. A session beneath another keeps none: the
     * session at the top shows what goes on in the tree.
     *
     * @return the session's status now
     */
    ManagedSession.Status refresh(Session session) {
        ManagedSession.Status status = statusOf(session.id());
        if (session.parentId() == null && status != storedStatus(session)) {
            // Two events of one tree may find the same status at once: the user is told by whoever changes it.
            AtomicBoolean kept = new AtomicBoolean();
            sessions.update(session.id(), stored -> {
                if (storedStatus(stored) == status) {
                    return stored;
                }
                kept.set(true);
                return status == ManagedSession.Status.IDLE
                        ? stored.withoutMetadata(ManagedSession.STATUS)
                        : stored.withMetadata(ManagedSession.STATUS, status.name());
            });
            if (kept.get()) {
                tell(session.userId(), new SessionLifecycleEvent.StatusChanged(session.id(), status));
            }
        }
        return status;
    }

    Subscription subscribe(UserId user, SessionLifecycleListener listener) {
        var channel = channels.<SessionLifecycleEvent>channel(user.value());
        return channel.subscribe(channel.lastSeq(), event -> listener.onEvent(event.value()))::close;
    }

    /** Tells the session's user; nobody, for a session nobody owns. */
    void tell(UserId user, SessionLifecycleEvent event) {
        if (user != null) {
            channels.<SessionLifecycleEvent>channel(user.value()).publish(event);
        }
    }

    @Override
    public void onEvent(SessionEvent event) {
        // What a turn says while it runs is nothing a list shows: only that it begins, asks, is answered and ends.
        switch (event.typed()) {
            case TurnStreamEvent.AskingLlm asking -> asking(event);
            case TurnInterruptionEvent.ApprovalRequested requested -> changed(event);
            case TurnInterruptionEvent.InputRequested requested -> changed(event);
            case SessionStreamEvent.Waiting waiting -> changed(event);
            case SessionStreamEvent.ApprovalResolved resolved -> changed(event);
            case SessionStreamEvent.Resumed resumed -> changed(event);
            case SessionStreamEvent.Done done -> changed(event);
            case SessionStreamEvent.Failed failed -> changed(event);
            case SessionStreamEvent.Other other when TITLE_FOUND.equals(event.kind()) ->
                    sessions.find(event.sessionId()).ifPresent(session -> tell(session.userId(),
                            new SessionLifecycleEvent.Renamed(session.id(),
                                    String.valueOf(event.details().get("title")))));
            default -> { }
        }
    }

    /**
     * The model is asked once in every round of every turn: a session already busy stays busy,
     * so its status is only found anew when it was something else — a turn that begins, a turn
     * that goes on after a question was answered.
     */
    private void asking(SessionEvent event) {
        topOf(event.sessionId())
                .filter(session -> storedStatus(session) != ManagedSession.Status.BUSY)
                .ifPresent(this::refresh);
    }

    /** Whichever session of the tree it happened in, it is the session the user sees that changes. */
    private void changed(SessionEvent event) {
        topOf(event.sessionId()).ifPresent(this::refresh);
    }

    /** The session at the top of the tree this one is in. */
    private Optional<Session> topOf(SessionId sessionId) {
        Optional<Session> session = sessions.find(sessionId);
        while (session.isPresent() && session.get().parentId() != null) {
            session = sessions.find(session.get().parentId());
        }
        return session;
    }
}
