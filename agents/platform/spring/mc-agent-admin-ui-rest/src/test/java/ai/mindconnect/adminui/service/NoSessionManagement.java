package ai.mindconnect.adminui.service;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.loop.domain.AgentDefinition;
import ai.mindconnect.agent.loop.domain.SessionDirectories;
import ai.mindconnect.agent.management.domain.ManagedMessage;
import ai.mindconnect.agent.management.domain.ManagedSession;
import ai.mindconnect.agent.management.domain.SessionAttachment;
import ai.mindconnect.agent.management.port.in.SessionManagement;
import ai.mindconnect.agent.session.domain.SessionSpec;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.Subscription;

import java.util.List;
import java.util.Optional;

/**
 * A session management in which nobody has a session. All a screen may ask it is a user's list;
 * everything else fails, so a test notices when more is asked.
 */
public final class NoSessionManagement implements SessionManagement {

    @Override
    public List<ManagedSession> getSessions(UserId user) {
        return List.of();
    }

    @Override
    public List<ManagedSession> getSessions() {
        return List.of();
    }

    @Override public ManagedSession createSession(SessionSpec spec) { throw new UnsupportedOperationException(); }
    @Override public SessionSpec specOn(UserId user, AgentId agent) { throw new UnsupportedOperationException(); }
    @Override public ManagedSession fork(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public ManagedSession forkAsChild(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public List<ManagedSession> getChildSessions(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public Optional<ManagedSession> findSession(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public ManagedSession rename(SessionId sessionId, String title) { throw new UnsupportedOperationException(); }
    @Override public ManagedSession changeDirectories(SessionId sessionId, SessionDirectories directories) {
        throw new UnsupportedOperationException();
    }
    @Override public ManagedSession setMetadata(SessionId sessionId, String key, Object value) {
        throw new UnsupportedOperationException();
    }
    @Override public ManagedSession attachFile(SessionId sessionId, SessionAttachment file) {
        throw new UnsupportedOperationException();
    }
    @Override public ManagedSession detachFile(SessionId sessionId, String fileName) {
        throw new UnsupportedOperationException();
    }
    @Override public ManagedSession changeAgent(SessionId sessionId, AgentDefinition agent) {
        throw new UnsupportedOperationException();
    }
    @Override public ManagedSession useAgent(SessionId sessionId, AgentId agent) {
        throw new UnsupportedOperationException();
    }
    @Override public Optional<AgentDefinition> findAgent(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public void delete(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public List<ManagedMessage> getMessages(SessionId sessionId) { throw new UnsupportedOperationException(); }
    @Override public int deleteMessageFrom(SessionId sessionId, long sequence) { throw new UnsupportedOperationException(); }
    @Override public int deleteMessagesInRange(SessionId sessionId, long from, long to) { throw new UnsupportedOperationException(); }
    @Override public Subscription listen(UserId user, SessionLifecycleListener listener) {
        throw new UnsupportedOperationException();
    }
}
