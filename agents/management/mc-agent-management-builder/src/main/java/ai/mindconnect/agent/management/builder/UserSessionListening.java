package ai.mindconnect.agent.management.builder;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.port.in.ScopedManagement;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.Subscription;

/**
 * One listener on every session of a user in one namespace ({@link ScopedManagement#listen}). It
 * hears the user's lifecycle as the session management tells it, and puts a listener of the turns
 * on each of the user's sessions at the top of a tree: the ones there are when it starts, each one
 * whose opening it is told, and — before the first turn can run — each one the runtime opens itself.
 * A session's lifecycle is told once, from the user's; the per-session listeners pass on the turns
 * alone. A session beneath another — a sub-agent's, a fork opened as a child — is heard with its tree
 * alone, so its turns are told once; what is told about such a session's lifecycle is not passed on.
 */
final class UserSessionListening implements Subscription {

    private final PluginManagementRuntime runtime;
    private final ScopeSupplier scopeSupplier;
    private final Scope scope;
    private final SessionListener listener;
    private final Consumer<UserSessionListening> closed;
    private final Map<SessionId, Subscription> sessions = new ConcurrentHashMap<>();
    private final AtomicBoolean open = new AtomicBoolean(true);
    private volatile Subscription lifecycle = () -> { };

    /**
     * @param scope  the namespace listened in, and the user listened to
     * @param closed told once the subscription is closed: how the runtime lets go of it
     */
    UserSessionListening(PluginManagementRuntime runtime, ScopeSupplier scopeSupplier, Scope scope, SessionListener listener,
                         Consumer<UserSessionListening> closed) {
        this.runtime = runtime;
        this.scopeSupplier = scopeSupplier;
        this.scope = scope;
        this.listener = listener;
        this.closed = closed;
    }

    /** Starts hearing: the user's lifecycle first, so no session opened meanwhile is missed. */
    UserSessionListening start() {
        in(() -> {
            lifecycle = runtime.sessionManagement().listen(user(), event -> in(() -> told(event)));
            runtime.sessionManagement().getSessions(user()).stream().map(ManagedSession::id).forEach(this::attach);
        });
        return this;
    }

    /** Told by the runtime of a session it opened in {@code where}, before it is handed out. */
    void opened(Scope where, Session session) {
        if (where.namespace().equals(scope.namespace()) && user().equals(session.userId())
                && session.parentId().isEmpty()) {
            in(() -> attach(session.id()));
        }
    }

    private void told(SessionLifecycleEvent event) {
        if (event instanceof SessionLifecycleEvent.Opened opened) {
            if (opened.session().parentId().isPresent()) {
                return;     // heard with the tree it stands in, as one of its sessions
            }
            if (runtime.sessionService().findSession(opened.sessionId()).isEmpty()) {
                return;     // of the user's sessions in another namespace
            }
            attach(opened.sessionId());
        }
        if (!sessions.containsKey(event.sessionId())) {
            return;
        }
        listener.session(event);
        if (event instanceof SessionLifecycleEvent.Deleted) {
            detach(event.sessionId());
        }
    }

    private void attach(SessionId sessionId) {
        if (open.get()) {
            sessions.computeIfAbsent(sessionId, id -> runtime.sessionService().listen(id, new TurnsOnly()));
            if (!open.get()) {
                detach(sessionId);      // closed meanwhile: close() may have missed it
            }
        }
    }

    /** Lets go of the listener on a session; whoever removes it closes it, so it is closed once. */
    private void detach(SessionId sessionId) {
        Subscription gone = sessions.remove(sessionId);
        if (gone != null) {
            gone.close();
        }
    }

    private UserId user() {
        return scope.user();
    }

    private void in(Runnable body) {
        scopeSupplier.runIn(scope, body);
    }

    @Override
    public void close() {
        if (open.compareAndSet(true, false)) {
            lifecycle.close();
            sessions.keySet().forEach(this::detach);
            closed.accept(this);
        }
    }

    /** Passes on what the turns of a session's tree say; its lifecycle comes from the user's. */
    private final class TurnsOnly implements SessionListener {

        @Override
        public void event(TurnEvent event) {
            listener.event(event);
        }

        @Override
        public void delta(TurnDelta delta) {
            listener.delta(delta);
        }

        @Override
        public void waiting(Turn turn) {
            listener.waiting(turn);
        }

        @Override
        public void ended(Turn turn) {
            listener.ended(turn);
        }

        @Override
        public void session(SessionLifecycleEvent event) {
            // told once, from the user's lifecycle
        }
    }
}
