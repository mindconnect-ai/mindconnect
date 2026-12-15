package ai.mindconnect.agent.scope;

import ai.mindconnect.scope.ThreadBinding;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The one {@link ScopeSupplier}: it answers with the scope the current thread is bound to, else with
 * its home scope; one without a home fails an unbound thread. Made by {@link ScopeSupplier#withHome}
 * and {@link ScopeSupplier#strict()}, one instance per runtime.
 *
 * <p>Whoever calls the runtime binds first with {@link #runIn}: a servlet filter around the request,
 * the task queue's worker around a task it runs, the runtime around a listener it calls back, start-up
 * work as the system. Everything underneath merely asks {@link #get()}.
 *
 * <p>A thread started <em>while bound</em> inherits the binding, so the virtual threads a turn fans
 * out to work where their parent did. A thread created elsewhere does not: a pooled platform thread
 * from start-up, the queue's task threads. A pool that grows <em>during</em> a bound request would keep
 * that request's scope on the new thread — create pools at start-up, or hand work to them through
 * {@link #wrap}.
 *
 * <p>Whoever has to know when work enters a namespace — to prepare it once, the first time it is used
 * after start (see {@link NamespaceFirstUse}) — registers with {@link #onBind}. The home namespace is
 * entered without a binding: whoever prepares namespaces prepares the {@linkplain #home() home} one at
 * start.
 */
public final class ThreadBoundScopeSupplier implements ScopeSupplier {

    private final ThreadBinding<Scope> bound = new ThreadBinding<>();
    private final Scope home;
    private final List<Consumer<Scope>> bindListeners = new CopyOnWriteArrayList<>();

    ThreadBoundScopeSupplier(Scope home) {
        this.home = home;
    }

    @Override
    public Scope get() {
        Scope scope = bound.current().orElse(null);
        if (scope != null) return scope;
        if (home != null) return home;
        throw new IllegalStateException("No scope is bound to thread '" + Thread.currentThread().getName()
                + "' — the entry point (request filter, task queue worker, start-up routine) did not bind one");
    }

    /** The scope of a thread nobody bound; empty for a strict supplier. */
    public Optional<Scope> home() {
        return Optional.ofNullable(home);
    }

    /** Whether the current thread has an explicit binding (the home scope does not count). */
    public boolean isBound() {
        return bound.current().isPresent();
    }

    /** Runs {@code body} with {@code scope} bound to the current thread; restores the previous binding after. */
    @Override
    public <T> T runIn(Scope scope, Supplier<T> body) {
        if (scope == null) throw new IllegalArgumentException("scope must not be null");
        Scope before = bound.current().orElse(null);
        return bound.runIn(scope, () -> {
            entered(before, scope);
            return body.get();
        });
    }

    /** {@link #runIn(Scope, Supplier)} for a body without a result. */
    @Override
    public void runIn(Scope scope, Runnable body) {
        runIn(scope, () -> {
            body.run();
            return null;
        });
    }

    /** {@link #runIn(Scope, Supplier)} for a body that throws — the task queue worker's shape. */
    @Override
    public <T> T callIn(Scope scope, Callable<T> body) throws Exception {
        if (scope == null) throw new IllegalArgumentException("scope must not be null");
        Scope before = bound.current().orElse(null);
        return bound.callIn(scope, () -> {
            entered(before, scope);
            return body.call();
        });
    }

    /**
     * Calls {@code listener} whenever a thread enters a namespace through
     * {@link #runIn} or {@link #callIn} — with the new scope already bound, before
     * the body runs. Not when a nested binding stays in the namespace the
     * thread already works in: that is no new entry. The listener runs on the
     * binding thread, on every such entry, so it has to be cheap after the first
     * time; an exception it throws fails the unit of work it was called for.
     */
    public void onBind(Consumer<Scope> listener) {
        if (listener == null) throw new IllegalArgumentException("listener must not be null");
        bindListeners.add(listener);
    }

    private void entered(Scope before, Scope scope) {
        if (bindListeners.isEmpty()) return;
        if (before != null && before.namespace().equals(scope.namespace())) return;
        for (Consumer<Scope> listener : bindListeners) {
            listener.accept(scope);
        }
    }

    /** Captures the current scope for a thread hop: the returned runnable binds it wherever it runs. */
    public Runnable wrap(Runnable body) {
        Scope scope = get();
        return () -> runIn(scope, body);
    }

    /** {@link #wrap(Runnable)} for a callable. */
    public <T> Callable<T> wrap(Callable<T> body) {
        Scope scope = get();
        return () -> callIn(scope, body);
    }

    @Override
    public String toString() {
        return "ThreadBoundScopeSupplier[" + (home == null ? "strict" : "home=" + home) + "]";
    }
}
