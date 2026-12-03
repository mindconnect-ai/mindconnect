package ai.mindconnect.agent.session.builder;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.domain.ContentPart;
import ai.mindconnect.agent.loop.domain.InterruptionAnswer;
import ai.mindconnect.agent.loop.domain.TurnId;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.Steering;
import ai.mindconnect.agent.session.domain.Turn;
import ai.mindconnect.agent.session.domain.TurnDelta;
import ai.mindconnect.agent.session.domain.TurnEvent;
import ai.mindconnect.agent.session.domain.TurnRequest;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionRuntime;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.in.TurnListener;
import ai.mindconnect.agent.session.port.in.TurnService;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * A {@link SessionRuntime} on a started plugin registry: the session and turn services are
 * what the registry's plugins provide, and closing stops the workers and closes the registry.
 */
public final class PluginSessionRuntime implements SessionRuntime {

    private final PluginRegistry registry;
    private final Runnable stopWorkers;
    /**
     * What listens with no handle of its own, which closing the runtime lets go: the listeners turns
     * were submitted with, until their turn has ended, and the listeners sessions were opened with.
     */
    private final Set<Subscription> listening = ConcurrentHashMap.newKeySet();
    /** The threads that wait for a turn to stand still, which closing the runtime interrupts. */
    private final Set<Thread> waiting = ConcurrentHashMap.newKeySet();

    /** The listener a turn was submitted with, held until the turn has ended. */
    private final class SubmittedTurnListener implements TurnListener, Subscription {

        private final TurnListener listener;
        /** The listener's place on the turn; nothing to close before it has one. */
        private volatile Subscription place = () -> { };

        SubmittedTurnListener(TurnListener listener) {
            this.listener = listener;
        }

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
            listening.remove(this);
            listener.ended(turn);
        }

        @Override
        public void close() {
            place.close();
        }
    }

    /**
     * @param registry    the started registry the runtime's plugins were installed in
     * @param stopWorkers stops the workers that run the turns, where they are this runtime's own,
     *                    and closes what the builder made for the runtime
     */
    PluginSessionRuntime(PluginRegistry registry, Runnable stopWorkers) {
        this.registry = registry;
        this.stopWorkers = stopWorkers;
    }

    private SessionService sessionService() {
        return registry.get(SessionService.class);
    }

    private TurnService turnService() {
        return registry.get(TurnService.class);
    }

    @Override
    public Session open(SessionSpec spec) {
        return sessionService().open(spec);
    }

    @Override
    public Session open(SessionSpec spec, SessionListener listener) {
        Session session = sessionService().open(spec);
        // Nobody knows the session yet: nothing happens in it before the listener is in place.
        listening.add(listen(session.id(), listener));
        return session;
    }

    @Override
    public Subscription listen(SessionId session, SessionListener listener) {
        return sessionService().listen(session, listener);
    }

    @Override
    public Session getSession(SessionId id) {
        return sessionService().find(id).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + id.value()));
    }

    @Override
    public Turn run(TurnRequest request) {
        return stoodStill(turnService().submit(request));
    }

    @Override
    public TurnId submit(TurnRequest request, TurnListener listener) {
        TurnId turnId = turnService().submit(request);
        SubmittedTurnListener submitted = new SubmittedTurnListener(listener);
        listening.add(submitted);
        submitted.place = turnService().follow(turnId, submitted);
        return turnId;
    }

    @Override
    public Turn getTurn(TurnId id) {
        return turnService().find(id).orElseThrow(() -> new IllegalArgumentException("There is no turn " + id.value()));
    }

    @Override
    public Turn resume(TurnId id, InterruptionAnswer... answers) {
        submitResume(id, answers);
        return stoodStill(id);
    }

    @Override
    public void submitResume(TurnId id, InterruptionAnswer... answers) {
        if (answers.length > 0) {
            turnService().resume(id, List.of(answers));
        }
    }

    @Override
    public Steering steer(TurnId id, List<ContentPart> content) {
        return turnService().steer(id, content);
    }

    @Override
    public void cancel(TurnId id) {
        turnService().cancel(id);
    }

    @Override
    public List<TurnMessage> getMessages(SessionId session) {
        return registry.get(SessionStore.class).messages(session);
    }

    /** Waits for the turn's next standstill; closing the runtime fails the wait. */
    private Turn stoodStill(TurnId turnId) {
        Thread waiter = Thread.currentThread();
        waiting.add(waiter);
        try {
            return turnService().awaitStandstill(turnId);
        } finally {
            waiting.remove(waiter);
        }
    }

    @Override
    public void close() {
        List.copyOf(listening).forEach(Subscription::close);
        waiting.forEach(Thread::interrupt);
        stopWorkers.run();
        registry.close();
    }
}
