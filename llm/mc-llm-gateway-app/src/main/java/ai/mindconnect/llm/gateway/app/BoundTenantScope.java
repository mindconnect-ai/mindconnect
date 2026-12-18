package ai.mindconnect.llm.gateway.app;

import ai.mindconnect.scope.Tenant;
import ai.mindconnect.scope.TenantScope;
import ai.mindconnect.scope.ThreadBinding;

import java.util.concurrent.Callable;

/**
 * The namespace the current thread was bound to: the server answers {@link TenantScope} per request,
 * from the path the request came in on. Whoever enters a unit of work binds it, the request filter and
 * the start-up seed; the stores underneath merely ask. Unbound is an error: a store that answered from
 * a default would write into a namespace nobody chose.
 */
class BoundTenantScope implements TenantScope {

    private final ThreadBinding<Tenant> bound = new ThreadBinding<>();

    @Override
    public Tenant tenant() {
        return bound.current().orElseThrow(() -> new IllegalStateException("No namespace is bound to thread '"
                + Thread.currentThread().getName() + "': the entry point (request filter, start-up seed) did not bind one"));
    }

    /** Runs {@code body} with {@code namespace} bound to the current thread; restores the previous binding after. */
    <T> T callIn(String namespace, Callable<T> body) throws Exception {
        return bound.callIn(Tenant.of(namespace), body);
    }

    /** {@link #callIn} for a body that neither answers nor throws a checked exception. */
    void runIn(String namespace, Runnable body) {
        bound.runIn(Tenant.of(namespace), () -> {
            body.run();
            return null;
        });
    }
}
