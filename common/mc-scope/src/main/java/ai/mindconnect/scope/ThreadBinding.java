package ai.mindconnect.scope;

import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

/**
 * A value bound to the current thread for the length of a unit of work — what a server answers its
 * scope from, the value chosen per request or per queued task. Whoever enters the unit of work binds
 * it; everything underneath merely asks {@link #current()}.
 *
 * <p>A thread started while bound inherits the binding, so the virtual threads a call fans out to work
 * where their parent did. Hence the rule: work split off for one call runs on a thread started for it
 * (a fresh virtual thread, such as {@code Executors.newVirtualThreadPerTaskExecutor()}), which inherits
 * exactly that call's binding; a long-lived service thread (a loop, scheduler, dispatcher or sweeper) is
 * started with {@code inheritInheritableThreadLocals(false)}, so it keeps no caller's binding for the work
 * of others. A binding nests: the previous one is back when the body ends.
 */
public final class ThreadBinding<T> {

    private final ThreadLocal<T> bound = new InheritableThreadLocal<>();

    /** The value the current thread is bound to; empty when it is not bound. */
    public Optional<T> current() {
        return Optional.ofNullable(bound.get());
    }

    /** Runs {@code body} with {@code value} bound to the current thread; restores the previous binding after. */
    public <R> R callIn(T value, Callable<R> body) throws Exception {
        if (value == null) throw new IllegalArgumentException("A binding needs its value");
        T before = bound.get();
        bound.set(value);
        try {
            return body.call();
        } finally {
            if (before == null) bound.remove(); else bound.set(before);
        }
    }

    /** {@link #callIn} for a body that throws no checked exception. */
    public <R> R runIn(T value, Supplier<R> body) {
        try {
            return callIn(value, body::get);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("A supplier threw a checked exception", e);
        }
    }
}
