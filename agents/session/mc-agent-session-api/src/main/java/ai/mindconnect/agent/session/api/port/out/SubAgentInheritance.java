package ai.mindconnect.agent.session.api.port.out;

/**
 * Which entries of a caller's session metadata the session of its sub-agent takes over, by key:
 * where the caller works, yes; what a store or a user interface keeps of that one session, no.
 * Without one, a sub-agent's session takes over everything — a program embedding the runtime keeps
 * nothing of one session alone in its metadata.
 */
@FunctionalInterface
public interface SubAgentInheritance {

    boolean inherits(String key);
}
