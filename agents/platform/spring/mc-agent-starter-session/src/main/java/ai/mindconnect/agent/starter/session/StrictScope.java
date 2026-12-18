package ai.mindconnect.agent.starter.session;

/**
 * Declared as a bean, makes the runtime's scope strict: a thread with no scope bound is refused instead of
 * working in {@code mindconnect.namespace}. The namespace starter declares it, for a server, where each request
 * binds its own namespace; without it the runtime works in the configured namespace. An application's own
 * {@code ScopeSupplier} bean beside it must be strict too, else the start fails.
 */
public final class StrictScope {
}
