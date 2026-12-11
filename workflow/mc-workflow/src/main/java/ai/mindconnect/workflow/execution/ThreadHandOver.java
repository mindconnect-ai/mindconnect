package ai.mindconnect.workflow.execution;

/**
 * Takes along what the host keeps on the run's thread (a tenant, a user) where the engine moves work to
 * another thread, which the engine knows nothing about: a parallel for-each runs its iterations on threads
 * of their own. The host hands it to a run as the attribute of this type
 * ({@link WorkflowContext#getAttribute(Class)}); a run without one carries nothing over.
 */
@FunctionalInterface
public interface ThreadHandOver {

    /** Nothing to take along: the body runs as it is. */
    ThreadHandOver NONE = body -> body;

    /** The body wrapped so that it runs with the calling thread's context. Called on the run's thread. */
    Runnable carry(Runnable body);
}
