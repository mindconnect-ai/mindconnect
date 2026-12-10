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

    private final ThreadBoundScopeSupplier scope = ThreadBoundScopeSupplier.strict();
    private final SessionRepository kept = new InMemorySessionRepository(scope);
    /** Lists the bound user's sessions alone, every one for the system; findByParent goes through findAll. */
    private final SessionRepository stored = new SessionRepository() {
        @Override
        public List<Session> findAll() {
            UserId user = scope.get().user();
            return kept.findAll().stream().filter(session -> user == null || user.equals(session.userId())).toList();
        }

        @Override
        public Session create(Session session) {
            return kept.create(session);
        }

        @Override
        public Optional<Session> find(SessionId id) {
            return kept.find(id);
        }

        @Override
        public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
            return kept.update(id, change);
        }

        @Override
        public boolean delete(SessionId id) {
            return kept.delete(id);
        }

        @Override
        public SessionSteering findSteering(SessionId id) {
            return kept.findSteering(id);
        }

        @Override
        public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
            return kept.updateSteering(id, change);
        }
    };

    @Test
    void lists_every_session_whoever_the_call_runs_for() {
        scope.runIn(Scope.of(ACME), () -> {
            stored.create(session("parent", ANNA, null));
            stored.create(session("job", null, "parent"));
            stored.create(session("bens", UserId.of("ben"), "parent"));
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
