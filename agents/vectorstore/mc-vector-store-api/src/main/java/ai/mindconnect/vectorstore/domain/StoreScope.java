package ai.mindconnect.vectorstore.domain;

import ai.mindconnect.agent.AgentId;
import ai.mindconnect.agent.SessionId;

import java.util.Optional;

/**
 * The lifecycle and visibility a store is tied to: a {@link Global} store, an agent's knowledge base
 * ({@link Agent}) or a chat's upload store ({@link Session}).
 */
public sealed interface StoreScope {

    /** A store of the namespace as a whole. */
    Global GLOBAL = new Global();

    static StoreScope agent(AgentId agent) {
        return new Agent(agent);
    }

    static StoreScope session(SessionId session) {
        return new Session(session);
    }

    /** The chat this scope ties a store to; empty unless it is a {@link Session}. */
    default Optional<SessionId> session() {
        return this instanceof Session s ? Optional.of(s.id()) : Optional.empty();
    }

    record Global() implements StoreScope {}

    record Agent(AgentId id) implements StoreScope {
        public Agent {
            if (id == null) throw new IllegalArgumentException("An agent scope needs an agent");
        }
    }

    record Session(SessionId id) implements StoreScope {
        public Session {
            if (id == null) throw new IllegalArgumentException("A session scope needs a session");
        }
    }
}
