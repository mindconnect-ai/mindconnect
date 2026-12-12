package ai.mindconnect.agent.management.port.in;

import ai.mindconnect.agent.session.port.out.SessionAgentResolver;

/**
 * The managed agents a session finds by name, its sub-agents among them: the one {@link SessionAgentResolver}
 * of the management, provided as a service of its own so that it can be decorated — the access plugin lets a
 * session call only the agents its user may use.
 */
@FunctionalInterface
public interface ManagedAgentResolver extends SessionAgentResolver {
}
