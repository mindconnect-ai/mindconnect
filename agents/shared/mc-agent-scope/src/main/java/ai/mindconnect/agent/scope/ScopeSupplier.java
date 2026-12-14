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
 *   <li>a library embedding the runtime works in one scope for its whole
 *       life — {@link #fixed(Scope)};</li>
 *   <li>a server chooses the scope per request or per queued task and binds
 *       it to the executing thread ({@link ThreadBoundScopeSupplier}).</li>
 * </ul>
 *
 * <p>Work that leaves its thread — a queued task, its completion — is
 * resumed with {@link #runIn} or {@link #callIn} in the scope it started in;
 * work that must see everything runs {@linkplain #runAsSystem as the system}.
 */
@FunctionalInterface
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
     * One scope for the life of the runtime — the library case. {@link #runIn} and {@link #callIn} put
     * another in its place for the body, on the calling thread alone, and restore it after: so the library's
     * work runs as the system, or for a user, where it says so. A thread the body starts — or a pool that grows
     * in it — does not take that scope along; work handed to another thread is given its scope explicitly.
     */
    static ScopeSupplier fixed(Scope scope) {
        if (scope == null) throw new IllegalArgumentException("scope must not be null");
        return new Fixed(scope);
    }

    /** {@link #fixed(Scope)} for the system of one namespace. */
    static ScopeSupplier fixed(Namespace namespace) {
        return fixed(Scope.system(namespace));
    }

    /** {@link #fixed(Scope)} for {@link Scope#local()}, the system of the default namespace. */
    static ScopeSupplier local() {
        return fixed(Scope.local());
    }

    /** A named class rather than a lambda so a fixed supplier prints as what it is. */
    final class Fixed implements ScopeSupplier {

        private final Scope scope;
        /** Not inheritable: a thread started while a body runs as the system or a user must not keep that scope. */
        private final ThreadLocal<Scope> bound = new ThreadLocal<>();

        private Fixed(Scope scope) {
            this.scope = scope;
        }

        /** The scope a body runs in where one is bound, else the one fixed. */
        @Override
        public Scope get() {
            Scope current = bound.get();
            return current != null ? current : scope;
        }

        @Override
        public void runIn(Scope scope, Runnable body) {
            callAs(scope, () -> {
                body.run();
                return null;
            });
        }

        @Override
        public <T> T callIn(Scope scope, Callable<T> body) throws Exception {
            if (scope == null) throw new IllegalArgumentException("scope must not be null");
            Scope before = bound.get();
            bound.set(scope);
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

        private <T> T callAs(Scope scope, Supplier<T> body) {
            try {
                return callIn(scope, body::get);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        /** The scope fixed for the runtime's life, whatever a body has bound right now. */
        public Scope scope() {
            return scope;
        }

        /** Two fixed suppliers are equal where they fix the same scope, as the record this was. */
        @Override
        public boolean equals(Object other) {
            return other instanceof Fixed fixed && scope.equals(fixed.scope);
        }

        @Override
        public int hashCode() {
            return scope.hashCode();
        }

        @Override
        public String toString() {
            return "Fixed[scope=" + scope + "]";
        }
    }
}
