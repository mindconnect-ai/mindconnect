package ai.mindconnect.agent.session.service;

import ai.mindconnect.agent.session.adapter.memory.InMemorySessionMessageRepository;
import ai.mindconnect.agent.session.adapter.memory.InMemorySessionRepository;
import java.time.Clock;

import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;

/** The store that keeps a session's messages in a repository of their own, over the repositories in memory. */
class DefaultSessionStoreContractTest extends SessionStoreContract {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));

    private SessionRepository sessions;

    @Override
    protected SessionStore store() {
        sessions = new InMemorySessionRepository(SCOPE);
        return new DefaultSessionStore(sessions,
                new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    }

    @Override
    protected SessionRepository sessions() {
        return sessions;
    }
}
