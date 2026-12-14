package ai.mindconnect.agent.scope;

import java.util.function.Supplier;

/**
 * Runs start-up work as the system of the installation's default namespace when nothing is
 * bound, so a {@link ThreadBoundScopeSupplier#strict() strict} scope does not
 * fail it.
 *
 * <p>Does nothing when there is nothing to bind: a runtime fixed to one
 * namespace, a scope somebody already bound, or no scope at all.
 */
public class StartupScope {

    private StartupScope() {
    }

    public static void run(ScopeSupplier scope, Namespace defaultNamespace, Runnable body) {
        call(scope, defaultNamespace, () -> {
            body.run();
            return null;
        });
    }

    public static <T> T call(ScopeSupplier scope, Namespace defaultNamespace, Supplier<T> body) {
        if (scope instanceof ThreadBoundScopeSupplier bound && !bound.isBound()) {
            return bound.runIn(Scope.system(defaultNamespace), body);
        }
        return body.get();
    }
}
