package ai.mindconnect.agent.session.service;

import java.time.Clock;

import ai.mindconnect.agent.session.api.port.out.SessionStore;
import ai.mindconnect.agent.scope.Namespace;
import ai.mindconnect.agent.scope.ScopeSupplier;

/** The store that keeps a session's messages in a repository of their own, over the repositories in memory. */
class DefaultSessionStoreContractTest extends SessionStoreContract {

    private static final ScopeSupplier SCOPE = ScopeSupplier.fixed(new Namespace("test"));

    @Override
    protected SessionStore store() {
        return new DefaultSessionStore(new InMemorySessionRepository(SCOPE),
                new InMemorySessionMessageRepository(SCOPE, Clock.systemUTC()));
    }
}
