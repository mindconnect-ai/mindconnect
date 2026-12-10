package ai.mindconnect.agent.management;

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
import ai.mindconnect.agent.session.domain.SessionStatus;
import ai.mindconnect.agent.session.port.in.SessionLifecycleListener;
import ai.mindconnect.agent.session.port.in.Subscription;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link SessionManagement#getDescendantSessions} walks the children, breadth first, each session once. */
class SessionDescendantsTest {

    private static ManagedSession session(String id) {
        return new ManagedSession(SessionId.of(id), UserId.of("ada"), Optional.empty(), Optional.empty(),
                Optional.empty(), ManagedSession.CHAT, SessionStatus.IDLE,
                SessionDirectories.NONE, Instant.EPOCH, Map.of());
    }

    /** Only the children are asked for; everything else fails. */
    private record Tree(Map<String, List<String>> children) implements SessionManagement {

        @Override
        public List<ManagedSession> getChildSessions(SessionId sessionId) {
            return children.getOrDefault(sessionId.value(), List.of()).stream()
                    .map(SessionDescendantsTest::session).toList();
        }

        @Override public List<ManagedSession> getSessions(UserId user) { throw new UnsupportedOperationException(); }
        @Override public List<ManagedSession> getSessions() { throw new UnsupportedOperationException(); }
        @Override public ManagedSession createSession(SessionSpec spec) { throw new UnsupportedOperationException(); }
        @Override public SessionSpec specOn(UserId user, AgentId agent) { throw new UnsupportedOperationException(); }
        @Override public ManagedSession fork(SessionId sessionId) { throw new UnsupportedOperationException(); }
        @Override public ManagedSession forkAsChild(SessionId sessionId) { throw new UnsupportedOperationException(); }
        @Override public Optional<ManagedSession> findSession(SessionId sessionId) {
            throw new UnsupportedOperationException();
        }
        @Override public ManagedSession rename(SessionId sessionId, String title) {
            throw new UnsupportedOperationException();
        }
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
        @Override public Optional<AgentDefinition> findAgent(SessionId sessionId) {
            throw new UnsupportedOperationException();
        }
        @Override public void delete(SessionId sessionId) { throw new UnsupportedOperationException(); }
        @Override public List<ManagedMessage> getMessages(SessionId sessionId) { throw new UnsupportedOperationException(); }
        @Override public int deleteMessageFrom(SessionId sessionId, long sequence) { throw new UnsupportedOperationException(); }
        @Override public int deleteMessagesInRange(SessionId sessionId, long from, long to) {
            throw new UnsupportedOperationException();
        }
        @Override public Subscription listen(UserId user, SessionLifecycleListener listener) {
            throw new UnsupportedOperationException();
        }
    }

    @Test
    void children_first_then_grandchildren() {
        SessionManagement management = new Tree(Map.of(
                "root", List.of("a", "b"),
                "a", List.of("a1"),
                "b", List.of("b1", "b2")));

        assertThat(management.getDescendantSessions(SessionId.of("root"))).extracting(s -> s.id().value())
                .containsExactly("a", "b", "a1", "b1", "b2");
    }

    @Test
    void a_link_back_up_ends_the_walk_instead_of_looping() {
        SessionManagement management = new Tree(Map.of("root", List.of("a"), "a", List.of("root", "a")));

        assertThat(management.getDescendantSessions(SessionId.of("root"))).extracting(s -> s.id().value())
                .containsExactly("a");
    }

    @Test
    void a_session_without_children_has_no_descendants() {
        assertThat(new Tree(Map.of()).getDescendantSessions(SessionId.of("root"))).isEmpty();
    }
}
