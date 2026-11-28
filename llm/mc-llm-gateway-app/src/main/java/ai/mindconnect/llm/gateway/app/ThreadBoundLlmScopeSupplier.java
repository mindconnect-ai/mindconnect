package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.llm.management.api.port.out.LlmScopeSupplier;

import java.util.concurrent.Callable;

/**
 * The namespace the current thread was bound to: the server answers
 * {@link LlmScopeSupplier} per request, from the path the request came in on.
 * Whoever enters a unit of work binds it, the request filter and the start-up
 * seed; the stores underneath merely ask.
 *
 * <p>A thread started while bound inherits the binding, so whatever a call
 * fans out to works where its parent did. Unbound is an error: a store that
 * answered from a default would write into a namespace nobody chose.
 */
class ThreadBoundLlmScopeSupplier implements LlmScopeSupplier {

    private final ThreadLocal<String> bound = new InheritableThreadLocal<>();

    @Override
    public String namespace() {
        String namespace = bound.get();
        if (namespace == null) {
            throw new IllegalStateException("No namespace is bound to thread '" + Thread.currentThread().getName()
                    + "': the entry point (request filter, start-up seed) did not bind one");
        }
        return namespace;
    }

    /** Runs {@code body} with {@code namespace} bound to the current thread; restores the previous binding after. */
    <T> T callIn(String namespace, Callable<T> body) throws Exception {
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("A binding needs its namespace");
        }
        String before = bound.get();
        bound.set(namespace);
        try {
            return body.call();
        } finally {
            if (before == null) {
                bound.remove();
            } else {
                bound.set(before);
            }
        }
    }

    /** {@link #callIn} for a body that neither answers nor throws a checked exception. */
    void runIn(String namespace, Runnable body) {
        try {
            callIn(namespace, () -> {
                body.run();
                return null;
            });
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("A runnable threw a checked exception", e);
        }
    }
}
