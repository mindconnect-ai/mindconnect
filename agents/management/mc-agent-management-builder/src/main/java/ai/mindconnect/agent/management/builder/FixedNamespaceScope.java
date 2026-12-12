package ai.mindconnect.agent.management.builder;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;

/**
 * The scope of a runtime fixed to one namespace, as the program gave it ({@code ScopeSupplier.fixed}),
 * where a call may still bind who acts: {@link #runIn} and {@link #callIn} bind the user and the
 * attributes of the scope they are given to the calling thread — not to the threads it starts — while
 * the namespace stays the fixed one, whatever the given scope names. Unbound, it answers as the
 * program's supplier does. So the stores keep working in the one namespace, and whatever asks for the
 * user — a turn's task, a user's environment — finds the one a {@code ScopedManagement} acts for, and the
 * management services ask the access policy for that user. {@code ScopeSupplier.fixed} binds a scope itself;
 * this one is kept for what it adds: the namespace stays pinned, and a supplier the program wrote itself,
 * which binds nothing, still lets a call act for a user or as the system.
 */
final class FixedNamespaceScope implements ScopeSupplier {

    private final ScopeSupplier fixed;
    /** Not inheritable, as {@code ScopeSupplier.fixed}: a thread started in a body does not keep its user. */
    private final ThreadLocal<Scope> bound = new ThreadLocal<>();

    private FixedNamespaceScope(ScopeSupplier fixed) {
        this.fixed = fixed;
    }

    /** {@code scope} as it is where scopes are bound per thread, else fixed to its namespace as described. */
    static ScopeSupplier of(ScopeSupplier scope) {
        return scope instanceof ThreadBoundScopeSupplier || scope instanceof FixedNamespaceScope
                ? scope : new FixedNamespaceScope(scope);
    }

    @Override
    public Scope get() {
        Scope scope = bound.get();
        return scope != null ? scope : fixed.get();
    }

    @Override
    public void runIn(Scope scope, Runnable body) {
        call(scope, () -> {
            body.run();
            return null;
        });
    }

    @Override
    public <T> T callIn(Scope scope, Callable<T> body) throws Exception {
        Scope before = bound.get();
        bound.set(scope.withNamespace(fixed.get().namespace()));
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

    private <T> T call(Scope scope, Supplier<T> body) {
        try {
            return callIn(scope, body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public String toString() {
        return "FixedNamespaceScope[" + fixed + "]";
    }
}
