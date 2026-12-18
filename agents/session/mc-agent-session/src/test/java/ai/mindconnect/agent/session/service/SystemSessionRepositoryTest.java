package ai.mindconnect.agent.session.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.port.out.SessionRepository;

/**
 * The runtime's own work lists as the system: a store that lists only the user's sessions — here one that
 * leaves out whatever is not the bound user's — lists them all through it, and the binding is the user's again
 * after.
 */
class SystemSessionRepositoryTest {

    private static final Namespace ACME = new Namespace("acme");
    private static final UserId ANNA = UserId.of("anna");

    private final ThreadBoundScopeSupplier scope = ScopeSupplier.strict();
    private final SessionRepository kept = new InMemorySessionRepository(scope);
    /** Lists the bound user's sessions alone, every one for the system; findByParent goes through findAll. */
    private final SessionRepository stored = new SessionRepository() {
        @Override
        public List<Session> findAll() {
            UserId user = scope.get().user();
            return kept.findAll().stream().filter(session -> user == null || user.equals(session.userId())).toList();
        }

        @Override
        public Session insert(Session session) {
            return kept.insert(session);
        }

        @Override
        public Optional<Session> findById(SessionId id) {
            return kept.findById(id);
        }

        @Override
        public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
            return kept.update(id, change);
        }

        @Override
        public boolean deleteById(SessionId id) {
            return kept.deleteById(id);
        }

        @Override
        public SessionSteering getSteering(SessionId id) {
            return kept.getSteering(id);
        }

        @Override
        public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
            return kept.updateSteering(id, change);
        }
    };

    @Test
    void lists_every_session_whoever_the_call_runs_for() {
        scope.runIn(Scope.system(ACME), () -> {
            stored.insert(session("parent", ANNA, null));
            stored.insert(session("job", null, "parent"));
            stored.insert(session("bens", UserId.of("ben"), "parent"));
        });
        SessionRepository everySession = SystemSessionRepository.of(stored, scope);

        scope.runIn(Scope.of(ACME, ANNA), () -> {
            assertThat(stored.findByParent(SessionId.of("parent"))).as("the store, for anna").isEmpty();
            assertThat(everySession.findByParent(SessionId.of("parent"))).extracting(session -> session.id().value())
                    .containsExactlyInAnyOrder("job", "bens");
            assertThat(everySession.findAll()).hasSize(3);
            assertThat(scope.get()).isEqualTo(Scope.of(ACME, ANNA));
        });
    }

    private static Session session(String id, UserId user, String parent) {
        return new Session(SessionId.of(id), user, Optional.ofNullable(parent).map(SessionId::of), null, Map.of(),
                Instant.parse("2026-12-01T10:00:00Z"));
    }
}
