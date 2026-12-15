package ai.mindconnect.agent.scope;

import java.util.function.Supplier;

/**
 * Runs start-up work as the system of the installation's default namespace where nobody acts:
 * on an unbound thread of a {@linkplain ScopeSupplier#strict() strict} supplier, which would fail it.
 *
 * <p>Does nothing where somebody acts: a scope somebody already bound, the home scope of a supplier
 * that has one, or no scope at all.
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
        if (scope instanceof ThreadBoundScopeSupplier bound && !bound.isBound() && bound.home().isEmpty()) {
            return bound.runIn(Scope.system(defaultNamespace), body);
        }
        return body.get();
    }
}
