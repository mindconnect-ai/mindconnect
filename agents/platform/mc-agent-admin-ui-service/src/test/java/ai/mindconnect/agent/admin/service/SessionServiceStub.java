package ai.mindconnect.agent.admin.service;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.TurnMessage;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.domain.SessionUsage;
import ai.mindconnect.agent.session.port.in.SessionListener;
import ai.mindconnect.agent.session.port.in.SessionService;
import ai.mindconnect.agent.session.port.in.Subscription;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A session service that knows a few sessions and what they used together with their child
 * sessions: the usage is counted by the runtime, the screens only ask. Everything else the port
 * offers fails, so a test notices when more is asked than it set up.
 */
public final class SessionServiceStub implements SessionService {

    private final Map<SessionId, SessionUsage> withChildren = new HashMap<>();

    /** A session that used {@code withChildren} together with the sessions under it. */
    public SessionServiceStub session(SessionId id, SessionUsage withChildren) {
        this.withChildren.put(id, withChildren);
        return this;
    }

    @Override
    public Optional<Session> findSession(SessionId sessionId) {
        return withChildren.containsKey(sessionId)
                ? Optional.of(new Session(sessionId, UserId.of("u"), Optional.empty(), null, Map.of(), Instant.EPOCH))
                : Optional.empty();
    }

    @Override
    public SessionUsage getUsageWithChildSessions(SessionId sessionId) {
        return withChildren.get(sessionId);
    }

    @Override
    public SessionUsage getUsage(SessionId sessionId) {
        throw new UnsupportedOperationException();
    }

    @Override public Session createSession(SessionSpec spec) { throw new UnsupportedOperationException(); }
    @Override public List<TurnMessage> getMessages(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public List<Session> getSessions(UserId user) { throw new UnsupportedOperationException(); }
    @Override public List<Session> getSubAgentSessions(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public Session changeAgent(SessionId sessionId, AgentDefinition agent) {
        throw new UnsupportedOperationException();
    }
    @Override public Subscription listen(SessionId sessionId, SessionListener listener) {
        throw new UnsupportedOperationException();
    }
}
