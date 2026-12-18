package ai.mindconnect.agent.session.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.domain.SessionLifecycleEvent;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.agent.session.port.out.SessionStore;
import ai.mindconnect.common.NotFoundException;

/**
 * {@link SessionService} over a {@link SessionStore}: gives a session its id and its time, says
 * that it was opened, keeps nothing itself.
 */
public final class DefaultSessionService implements SessionService {

    private final SessionStore sessionStore;
    /** For a user's sessions, which the store does not list. */
    private final SessionRepository repository;
    private final SessionFork fork;
    private final SessionUsageReader usageReader;
    private final SessionEventHub sessionEventHub;

    /**
     * @param sessionEventHub where sessions are heard and an opened one is told; the same hub
     *               the turn service is given, which is where the turns' events come from
     */
    public DefaultSessionService(SessionStore sessionStore, SessionRepository repository, SessionFork fork,
                                 SessionUsageReader usageReader, SessionEventHub sessionEventHub) {
        this.sessionStore = sessionStore;
        this.repository = repository;
        this.fork = fork;
        this.usageReader = usageReader;
        this.sessionEventHub = sessionEventHub;
    }

    @Override
    public Session createSession(SessionSpec spec) {
        Session session = new Session(newId(), spec.userId(), Optional.ofNullable(spec.parentId().orElse(null)),
                spec.agent(), spec.metadata(), Instant.now());
        Session opened = session;
        if (spec.source().isPresent()) {
            opened = fork.keep(session, existing(spec.source().get()).id());
        } else {
            sessionStore.insert(session);
        }
        sessionEventHub.publish(new SessionLifecycleEvent.Opened(opened));
        return opened;
    }

    @Override
    public Optional<Session> findSession(SessionId sessionId) {
        return sessionStore.findById(sessionId);
    }

    @Override
    public List<TurnMessage> getMessages(SessionId sessionId) {
        return sessionStore.findMessages(sessionId);
    }

    @Override
    public List<Session> getSessions(UserId user) {
        return repository.findByUser(user);
    }

    @Override
    public List<Session> getSubAgentSessions(SessionId sessionId) {
        return repository.findByParent(sessionId).stream()
                .filter(session -> session.subAgentSessionName().isPresent())
                .toList();
    }

    @Override
    public Session changeAgent(SessionId sessionId, AgentDefinition agent) {
        return sessionStore.update(sessionId, session -> session.withAgent(agent)).orElseThrow(() ->
                new NotFoundException("There is no session " + sessionId));
    }

    @Override
    public Subscription listen(SessionId sessionId, SessionListener listener) {
        return sessionEventHub.listen(sessionId, listener);
    }

    @Override
    public SessionUsage getUsage(SessionId sessionId) {
        return usageReader.usage(sessionId);
    }

    @Override
    public SessionUsage getUsageWithChildSessions(SessionId sessionId) {
        return usageReader.usageIncludingChildSessions(sessionId);
    }

    private Session existing(SessionId sessionId) {
        return sessionStore.findById(sessionId).orElseThrow(() ->
                new NotFoundException("There is no session " + sessionId));
    }

    private static SessionId newId() {
        return SessionId.of(UUID.randomUUID().toString());
    }
}
