package ai.mindconnect.agent.host.namespace;

import java.util.Optional;

import ai.mindconnect.agent.scope.Namespace;

/**
 * The namespace a browser user chose to work in, kept by the host for as long as its session lasts; API clients
 * name the namespace on the request instead.
 */
public interface NamespaceChoice {

    /** The key a host keeps the choice under in its session. */
    String SESSION_KEY = "mindconnect.namespace";

    /** The choice, if the request has a session that holds one; never creates a session. */
    Optional<Namespace> selected();

    /** Keeps {@code namespace} in the session the request already has; never creates one. */
    void rememberIfSession(Namespace namespace);

    /** Forgets the choice — the user is no longer a member, say. */
    void clear();
}
