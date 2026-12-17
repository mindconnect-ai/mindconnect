package ai.mindconnect.agent.session.taskqueue.service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.TurnInterruptionEvent;
import ai.mindconnect.agent.loop.domain.TurnStreamEvent;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.domain.SessionStreamEvent;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.out.SessionEventPublisher;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.taskqueue.TaskListener;
import ai.mindconnect.taskqueue.TaskRecord;

/**
 * Says when the status of a session tree changes: reads it anew at the points where it can change
 * and tells it, for the session at the top of the tree, when it is not what was told last.
 *
 * <p>The points are what the turns of the tree say — a turn begins, asks, is answered, goes on,
 * stands still — and two ends no turn says anything after: a turn's task has ended, once what it
 * left behind was handed on as a new turn or refused, and the report of a sub-agent's turn in the
 * background has ended. What a turn says while it runs changes nothing.
 *
 * <p>What was told last is kept in this object, as the events themselves are: after a restart a
 * tree counts as idle until something happens in it.
 */
final class SessionStatusPublisher implements SessionListener, TaskListener {

    private final Function<SessionId, SessionStatus> status;
    private final Supplier<SessionStore> sessionStore;
    private final Supplier<SessionEventPublisher> publisher;
    private final Supplier<ScopeSupplier> scope;
    /** The status told last for each tree that is not idle, by namespace and the session at its top. */
    private final Map<String, SessionStatus> told = new ConcurrentHashMap<>();

    /** @param status where a session tree stands right now, as the turn service reads it */
    SessionStatusPublisher(Function<SessionId, SessionStatus> status, Supplier<SessionStore> sessionStore,
                           Supplier<SessionEventPublisher> publisher, Supplier<ScopeSupplier> scope) {
        this.status = status;
        this.sessionStore = sessionStore;
        this.publisher = publisher;
        this.scope = scope;
    }

    @Override
    public void onEvent(TurnEvent event) {
        switch (event.event()) {
            // The model is asked once in every round of every turn: a tree already busy stays busy,
            // so its status is only read anew when it was something else — a turn that begins, a
            // turn that goes on after a question was answered.
            case TurnStreamEvent.AskingLlm asking -> topOf(event.sessionId())
                    .filter(top -> told.get(key(top)) != SessionStatus.BUSY).ifPresent(this::refresh);
            case TurnInterruptionEvent.ApprovalRequested requested -> changed(event.sessionId());
            case TurnInterruptionEvent.InputRequested requested -> changed(event.sessionId());
            case SessionStreamEvent.Waiting waiting -> changed(event.sessionId());
            case SessionStreamEvent.ApprovalResolved resolved -> changed(event.sessionId());
            case SessionStreamEvent.Resumed resumed -> changed(event.sessionId());
            default -> { }
        }
    }

    @Override
    public void onEvent(SessionLifecycleEvent event) {
        if (event instanceof SessionLifecycleEvent.Deleted deleted) {
            told.remove(key(deleted.sessionId()));
        }
    }

    /**
     * A turn's task or a background report has ended. Heard after the listener that tells the
     * turn's end and hands its steering messages on, so the tree is read as that left it; in the
     * scope the task was submitted in.
     */
    @Override
    public void onTerminal(TaskRecord task) {
        Optional<SessionId> sessionId = TurnTaskMapper.TYPE.equals(task.type())
                ? Optional.of(SessionId.of((String) task.payload().get(TurnTaskMapper.SESSION_ID)))
                : BackgroundTurnReporter.callerSessionOf(task);
        sessionId.ifPresent(ended -> scope.get().runIn(CallerBoundWorker.scopeOf(task), () -> changed(ended)));
    }

    /** Whichever session of the tree it happened in, it is the tree's status that may have changed. */
    private void changed(SessionId sessionId) {
        topOf(sessionId).ifPresent(this::refresh);
    }

    /**
     * Reads the tree's status and tells it where it differs from what was told last. One tree at
     * a time, telling included: two turns of one tree report on two threads, and whoever read
     * later must also tell later.
     */
    private void refresh(SessionId top) {
        told.compute(key(top), (key, last) -> {
            SessionStatus now = status.apply(top);
            if (now != (last == null ? SessionStatus.IDLE : last)) {
                publisher.get().publish(new SessionLifecycleEvent.StatusChanged(top, now));
            }
            return now == SessionStatus.IDLE ? null : now;
        });
    }

    private String key(SessionId top) {
        return scope.get().namespace().value() + "/" + top.value();
    }

    /** The session at the top of the tree; empty for a session that is gone. */
    private Optional<SessionId> topOf(SessionId sessionId) {
        Optional<Session> session = sessionStore.get().findById(sessionId);
        while (session.isPresent() && session.get().parentId().isPresent()) {
            session = session.get().parentId().flatMap(sessionStore.get()::findById);
        }
        return session.map(Session::id);
    }
}
