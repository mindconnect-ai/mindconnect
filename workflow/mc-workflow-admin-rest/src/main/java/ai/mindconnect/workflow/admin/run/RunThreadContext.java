package ai.mindconnect.workflow.admin.run;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Carries whatever the host keeps on the request thread (a tenant, a user) into
 * a workflow run, which the workflow area knows nothing about: {@link #carry}
 * when work moves to another thread, {@link #call} when it stays, since what the
 * host adds for a run is not on the request thread by itself either.
 */
@FunctionalInterface
public interface RunThreadContext {

    /** Nothing to carry: the body runs as it is. */
    RunThreadContext NONE = body -> body;

    /** The body wrapped so that it runs with the caller's thread context. Called on the caller's thread. */
    Runnable carry(Runnable body);

    /** Runs {@code body} right here, with the context {@link #carry} gives it, and returns its result. */
    default <T> T call(Supplier<T> body) {
        AtomicReference<T> result = new AtomicReference<>();
        carry(() -> result.set(body.get())).run();
        return result.get();
    }
}
