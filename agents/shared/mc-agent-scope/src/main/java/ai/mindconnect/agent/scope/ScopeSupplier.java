package ai.mindconnect.agent.scope;

import ai.mindconnect.scope.Tenant;
import ai.mindconnect.scope.TenantScope;

import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * The {@link Scope} the runtime is working in <em>right now</em>.
 *
 * <p>The namespace is the one storage partition; every repository adapter
 * takes this supplier and asks it on every call. Nothing above the adapters names it —
 * domain objects, ids, ports and services carry no namespace. What they get
 * instead is this: a way to ask. How the answer comes about is the host's
 * business:
 *
 * <ul>
 *   <li>a library or a local installation has a home scope that acts where nothing is bound —
 *       {@link #withHome(Scope)};</li>
 *   <li>a server has none and binds the scope per request or per queued task —
 *       {@link #strict()}.</li>
 * </ul>
 *
 * <p>Both are the one {@link ThreadBoundScopeSupplier}, one instance per runtime.
 *
 * <p>Work that leaves its thread — a queued task, its completion — is
 * resumed with {@link #runIn} or {@link #callIn} in the scope it started in;
 * work that must see everything runs {@linkplain #runAsSystem as the system}.
 */
public interface ScopeSupplier extends Supplier<Scope>, TenantScope {

    /** The scope of the current unit of work. Never {@code null}. */
    @Override
    Scope get();

    /** Shorthand for {@code get().namespace()}. */
    default Namespace namespace() {
        return get().namespace();
    }

    /** The scope as the areas beside the agents ask for it: namespace and user as plain strings. */
    @Override
    default Tenant tenant() {
        Scope scope = get();
        return new Tenant(scope.namespace().value(), scope.user() == null ? null : scope.user().value());
    }

    /** Runs {@code body} in {@code scope}: bound to the thread where scopes are bound, as it is otherwise. */
    default void runIn(Scope scope, Runnable body) {
        body.run();
    }

    default <T> T runIn(Scope scope, Supplier<T> body) {
        return body.get();
    }

    /** {@link #runIn} for a body that answers and throws — a queued task's execution. */
    default <T> T callIn(Scope scope, Callable<T> body) throws Exception {
        return body.call();
    }

    /**
     * Runs {@code body} as the system: in the current namespace, {@linkplain Scope#system marked} as the system —
     * for internal work that must see and change everything whoever's work started it, such as a sweep, a
     * migration or a seeding. A supplier that binds nothing runs it as it is.
     */
    default void runAsSystem(Runnable body) {
        runIn(systemScope(), body);
    }

    /** {@link #runAsSystem(Runnable)} for a body that answers. */
    default <T> T callAsSystem(Supplier<T> body) {
        try {
            return callIn(systemScope(), body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The current scope as the system's: its namespace and attributes, without its user. */
    private Scope systemScope() {
        Scope current = get();
        return Scope.system(current.namespace()).withAttributes(current.attributes());
    }

    /**
     * A supplier with a home scope — a local, single-user installation, a library, a store fixed to one
     * namespace: a thread nobody bound works in {@code home}.
     */
    static ThreadBoundScopeSupplier withHome(Scope home) {
        if (home == null) throw new IllegalArgumentException("home must not be null");
        return new ThreadBoundScopeSupplier(home);
    }

    /** {@link #withHome(Scope)} for the system of one namespace. */
    static ThreadBoundScopeSupplier withHome(Namespace namespace) {
        return withHome(Scope.system(namespace));
    }

    /** {@link #withHome(Scope)} for {@link Scope#local()}, the system of the default namespace. */
    static ThreadBoundScopeSupplier local() {
        return withHome(Scope.local());
    }

    /** A supplier without a home — a server: a thread nobody bound fails, whoever forgot to bind it. */
    static ThreadBoundScopeSupplier strict() {
        return new ThreadBoundScopeSupplier(null);
    }
}
