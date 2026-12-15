package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.scope.Scope;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.port.out.MultiToolProvider;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;

/**
 * The providers the warm-up test drives, registered through
 * {@code META-INF/services} so they arrive the way real ones do — through the
 * ServiceLoader, not through a constructor.
 *
 * <p>They talk to each other through static state on purpose: the registry
 * builds its own instances, so a test can only reach them from the outside.
 * {@link #reset()} puts that state back between tests.
 */
public final class WarmUpProviders {

    private WarmUpProviders() {
    }

    /** How long {@link Slow#bind} takes before the bundle is ready. */
    static volatile long slowBindMillis = 300;
    /** How many attempts {@link Flaky#bind} throws on before it works. */
    static volatile int flakyFailures = 2;
    /** Whether {@link Throwing} throws when asked. */
    static volatile boolean throwFromIsAvailable = true;

    static final AtomicInteger slowBinds = new AtomicInteger();
    static final AtomicInteger flakyBinds = new AtomicInteger();
    /** Sessions {@link Fast} was asked to release, in order. */
    static final java.util.List<ai.mindconnect.agent.SessionId> fastReleases =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    /** The scope {@link Fast} was bound in; empty where its thread had none. */
    static volatile Optional<Scope> fastBindScope = Optional.empty();
    /** How often {@link Fast} was closed. */
    static final AtomicInteger fastCloses = new AtomicInteger();

    static void reset() {
        slowBindMillis = 300;
        flakyFailures = 2;
        throwFromIsAvailable = true;
        slowBinds.set(0);
        flakyBinds.set(0);
        fastReleases.clear();
        fastCloses.set(0);
        fastBindScope = Optional.empty();
    }

    /** Ready, but not at once — like an MCP server that has to be spawned. */
    public static final class Slow implements MultiToolProvider {
        private volatile boolean bound;

        @Override public Set<String> toolNames() { return bound ? Set.of("slow_tool") : Set.of(); }

        @Override public String group() { return "warmup-slow"; }

        @Override
        public void bind(ToolEnvironment env) {
            slowBinds.incrementAndGet();
            try {
                Thread.sleep(slowBindMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            bound = true;
        }

        @Override public boolean isAvailable() { return bound; }

        @Override
        public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> scope) {
            return Optional.empty();
        }
    }

    /** Ready the moment it is asked — like every in-process provider. */
    public static final class Fast implements MultiToolProvider, AutoCloseable {
        private volatile boolean bound;

        @Override public Set<String> toolNames() { return bound ? Set.of("fast_tool") : Set.of(); }

        @Override public String group() { return "warmup-fast"; }

        @Override public void releaseSession(ai.mindconnect.agent.SessionId sessionId) {
            fastReleases.add(sessionId);
        }

        @Override
        public void bind(ToolEnvironment env) {
            // Like a provider that lists a namespace's store while it binds: the scope of the binding thread.
            fastBindScope = env.find(ScopeSupplier.class).filter(ThreadBoundScopeSupplier.class::isInstance)
                    .map(ThreadBoundScopeSupplier.class::cast).filter(ThreadBoundScopeSupplier::isBound)
                    .map(ScopeSupplier::get);
            bound = true;
        }

        @Override public boolean isAvailable() { return bound; }

        @Override public void close() { fastCloses.incrementAndGet(); }

        @Override
        public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> scope) {
            return Optional.empty();
        }
    }

    /** Cannot say whether it is ready — a broken health check. */
    public static final class Throwing implements MultiToolProvider {
        @Override public Set<String> toolNames() { return Set.of("throwing_tool"); }

        @Override public String group() { return "warmup-throwing"; }

        @Override public void bind(ToolEnvironment env) { }

        @Override
        public boolean isAvailable() {
            if (throwFromIsAvailable) throw new IllegalStateException("cannot say");
            return true;
        }

        @Override
        public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> scope) {
            return Optional.empty();
        }
    }

    /** Fails a few times first — like a container runtime that starts late. */
    public static final class Flaky implements MultiToolProvider {
        private volatile boolean bound;

        @Override public Set<String> toolNames() { return bound ? Set.of("flaky_tool") : Set.of(); }

        @Override public String group() { return "warmup-flaky"; }

        @Override
        public void bind(ToolEnvironment env) {
            if (flakyBinds.incrementAndGet() <= flakyFailures) {
                throw new IllegalStateException("not yet, attempt " + flakyBinds.get());
            }
            bound = true;
        }

        @Override public boolean isAvailable() { return bound; }

        @Override
        public Optional<Tool> create(String toolName, ToolBinding binding, Optional<ToolCallScope> scope) {
            return Optional.empty();
        }
    }
}
