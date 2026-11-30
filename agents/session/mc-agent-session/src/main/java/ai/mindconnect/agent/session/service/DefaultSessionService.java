package ai.mindconnect.agent.session.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionStore;

/** {@link SessionService} over a {@link SessionStore}: gives a session its id and its time, keeps nothing itself. */
public final class DefaultSessionService implements SessionService {

    private final SessionStore sessions;
    /** For a user's sessions, which the store does not list. */
    private final SessionRepository repository;
    private final SessionFork fork;
    private final SessionEventHub events;

    /**
     * @param events where session events are heard; the same hub the turn
     *               service is given, which is where they come from
     */
    public DefaultSessionService(SessionStore sessions, SessionRepository repository, SessionFork fork,
                                 SessionEventHub events) {
        this.sessions = sessions;
        this.repository = repository;
        this.fork = fork;
        this.events = events;
    }

    @Override
    public Session open(SessionSpec spec) {
        if (spec.agent() == null) {
            throw new IllegalArgumentException("A session needs an agent");
        }
        Session session = new Session(newId(), spec.userId(), spec.parentId(),
                spec.agent(), spec.metadata(), Instant.now());
        sessions.create(session);
        return session;
    }

    @Override
    public Optional<Session> find(SessionId sessionId) {
        return sessions.find(sessionId);
    }

    @Override
    public List<Session> list(UserId user) {
        return repository.findByUser(user);
    }

    @Override
    public Session fork(SessionId sessionId) {
        Session source = existing(sessionId);
        return fork.copyOf(source, source.parentId(), UnaryOperator.identity());
    }

    @Override
    public Session forkAsChild(SessionId sessionId) {
        return fork.copyOf(existing(sessionId), sessionId, UnaryOperator.identity());
    }

    @Override
    public Session changeAgent(SessionId sessionId, AgentDefinition agent) {
        existing(sessionId);
        return sessions.update(sessionId, session -> session.withAgent(agent));
    }

    @Override
    public Subscription subscribe(SessionId sessionId, SessionEventListener listener) {
        return events.stream(sessionId, false, listener);
    }

    @Override
    public Subscription subscribeIncludingChildSessions(SessionId sessionId, SessionEventListener listener) {
        return events.stream(sessionId, true, listener);
    }

    private Session existing(SessionId sessionId) {
        return sessions.find(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId));
    }

    private static SessionId newId() {
        return SessionId.of(UUID.randomUUID().toString());
    }
}
