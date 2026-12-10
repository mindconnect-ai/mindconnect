package ai.mindconnect.agent.session.service;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.UserId;
import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.domain.Session;
import ai.mindconnect.agent.session.domain.SessionSteering;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The sessions as the system sees them: every list asked as the system of the namespace the current scope
 * works in, so a store that lists only what the scope's user may read lists them all. For the runtime's own
 * work that has to see beyond the user it runs for — a session's children, their usage, the turns under a
 * session — never for what is shown to a user.
 */
public final class SystemSessionRepository implements SessionRepository {

    private final SessionRepository sessionRepository;
    private final ScopeSupplier scope;

    private SystemSessionRepository(SessionRepository sessionRepository, ScopeSupplier scope) {
        this.sessionRepository = sessionRepository;
        this.scope = scope;
    }

    public static SessionRepository of(SessionRepository sessionRepository, ScopeSupplier scope) {
        return sessionRepository instanceof SystemSessionRepository ? sessionRepository
                : new SystemSessionRepository(sessionRepository, scope);
    }

    /** The registry's sessions as the system sees them, the registry asked at each call. */
    public static Supplier<SessionRepository> of(PluginRegistry registry) {
        return () -> of(registry.get(SessionRepository.class), registry.get(ScopeSupplier.class));
    }

    @Override
    public Session insert(Session session) {
        return sessionRepository.insert(session);
    }

    @Override
    public Optional<Session> findById(SessionId id) {
        return sessionRepository.findById(id);
    }

    @Override
    public Optional<Session> update(SessionId id, UnaryOperator<Session> change) {
        return sessionRepository.update(id, change);
    }

    @Override
    public List<Session> findByUser(UserId user) {
        return asSystem(() -> sessionRepository.findByUser(user));
    }

    @Override
    public List<Session> findByParent(SessionId parent) {
        return asSystem(() -> sessionRepository.findByParent(parent));
    }

    @Override
    public List<Session> findAll() {
        return asSystem(sessionRepository::findAll);
    }

    @Override
    public boolean deleteById(SessionId id) {
        return sessionRepository.deleteById(id);
    }

    @Override
    public SessionSteering getSteering(SessionId id) {
        return sessionRepository.getSteering(id);
    }

    @Override
    public SessionSteering updateSteering(SessionId id, UnaryOperator<SessionSteering> change) {
        return sessionRepository.updateSteering(id, change);
    }

    private <T> T asSystem(Supplier<T> body) {
        Scope current = scope.get();
        if (current.userIfAny().isEmpty()) {
            return body.get();
        }
        AtomicReference<T> result = new AtomicReference<>();
        scope.runIn(Scope.of(current.namespace()), () -> result.set(body.get()));
        return result.get();
    }
}
