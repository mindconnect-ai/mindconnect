package ai.mindconnect.agent.session.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.session.api.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.api.domain.SessionSpec;
import ai.mindconnect.agent.session.api.port.in.SessionEventListener;
import ai.mindconnect.agent.session.api.port.in.SessionService;
import ai.mindconnect.agent.session.api.port.in.Subscription;
import ai.mindconnect.agent.session.api.port.out.SessionStore;

/** {@link SessionService} over a {@link SessionStore}: gives a session its id and its time, keeps nothing itself. */
public final class DefaultSessionService implements SessionService {

    private final SessionStore sessions;
    private final SessionEventHub events;

    /**
     * @param events where session events are heard; the same hub the turn
     *               service is given, which is where they come from
     */
    public DefaultSessionService(SessionStore sessions, SessionEventHub events) {
        this.sessions = sessions;
        this.events = events;
    }

    @Override
    public Session open(SessionSpec spec) {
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
    public Session changeAgent(SessionId sessionId, AgentDefinition agent) {
        existing(sessionId);
        return sessions.update(sessionId, session -> session.withAgent(agent));
    }

    @Override
    public Subscription stream(SessionId sessionId, boolean includingChildSession, SessionEventListener listener) {
        return events.stream(sessionId, includingChildSession, listener);
    }

    private Session existing(SessionId sessionId) {
        return sessions.find(sessionId).orElseThrow(() ->
                new IllegalArgumentException("There is no session " + sessionId));
    }

    private static SessionId newId() {
        return SessionId.of(UUID.randomUUID().toString());
    }
}
