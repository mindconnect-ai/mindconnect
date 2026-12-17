package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.scope.ThreadBoundScopeSupplier;
import ai.mindconnect.agent.loop.tool.BoundToolResolver;
import ai.mindconnect.agent.loop.tool.PinnedParamsTool;
import ai.mindconnect.agent.SessionId;
import ai.mindconnect.agent.loop.port.out.Tool;
import ai.mindconnect.agent.loop.domain.ToolBinding;
import ai.mindconnect.agent.tool.domain.ConnectionSpec;
import ai.mindconnect.agent.tool.domain.ToolCallScope;
import ai.mindconnect.agent.tool.domain.ToolRequest;
import ai.mindconnect.agent.tool.port.out.ConnectionTester;
import ai.mindconnect.agent.tool.port.out.ConnectionResolver;
import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.agent.tool.port.out.ToolProvider;
import ai.mindconnect.agent.tool.port.out.ToolRegistry;
import ai.mindconnect.common.TestOnly;
import ai.mindconnect.schema.Schema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@link ToolRegistry} over the {@link ToolProvider}s the {@link ServiceLoader} finds on the classpath.
 *
 * <p>Names are resolved live on every call, so a provider backed by mutable data surfaces additions and
 * removals without a restart; only the provider <em>set</em> is fixed at construction. Between providers
 * that serve one name the first wins.
 *
 * <p>A program that builds its runtime in code gives its own providers to {@link #deferred} instead: they
 * sit beside the classpath's, bound at once, and a name the classpath already has is refused, since one
 * name has to mean one tool.
 */
public class SpiToolRegistry implements ToolRegistry, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(SpiToolRegistry.class);

    /**
     * How long to wait before each further binding attempt. Four retries over
     * roughly a minute: long enough for a container runtime that starts
     * alongside the application, short enough that nobody waits on it.
     */
    private static final long[] RETRY_DELAYS = { 2_000L, 5_000L, 15_000L, 45_000L };

    /**
     * How long the constructor gives the first round of binds before it
     * returns anyway: in-process providers bind in microseconds and should be
     * there for a turn run on the next line; the others join later.
     */
    private static final long FIRST_ROUND_GRACE_MS = 200L;

    /** The classpath's providers, then the program's own. */
    private final List<ToolProvider> providers;
    /** The classpath's providers, which bind in the warm-up; the program's own are bound at construction. */
    private final List<ToolProvider> classpathProviders;
    /** The providers whose bind went through; only those are asked for tools. */
    private final Set<ToolProvider> boundProviders = ConcurrentHashMap.newKeySet();
    /**
     * Says which unavailable tool an agent names, once: the runtime's, from the environment, where it holds
     * two registries over the same class path — the builder's built-in tools beside its tool registry.
     */
    private final UnavailableToolWarning ownWarning = new UnavailableToolWarning();
    private final List<Thread> warmUpThreads = new CopyOnWriteArrayList<>();
    private final long[] retryDelays;
    private final ToolEnvironment environment;
    private final AtomicBoolean warmedUp = new AtomicBoolean();
    private volatile CountDownLatch firstRound = new CountDownLatch(0);

    public SpiToolRegistry(ToolEnvironment environment) {
        this(environment, Thread.currentThread().getContextClassLoader());
    }

    public SpiToolRegistry(ToolEnvironment environment, ClassLoader classLoader) {
        this(environment, classLoader, RETRY_DELAYS, true, List.of());
    }

    /**
     * The registry without the warm-up: it is built, and nothing of the classpath is bound until
     * {@link #warmUp()} is called.
     *
     * <p>For a host that starts in phases: binding asks the environment for
     * services, and a host whose environment resolves those from a container
     * that is still starting would have the warm-up queue behind its own startup.
     *
     * <p>{@code given} are the program's own providers, beside the classpath's, bound at once.
     *
     * @throws IllegalArgumentException when a given provider's name is taken already
     */
    public static SpiToolRegistry deferred(ToolEnvironment environment, List<ToolProvider> given) {
        return new SpiToolRegistry(environment, Thread.currentThread().getContextClassLoader(),
                RETRY_DELAYS, false, given);
    }

    /** For tests: the same registry with its own patience. */
    @TestOnly
    SpiToolRegistry(ToolEnvironment environment, ClassLoader classLoader, long[] retryDelays) {
        this(environment, classLoader, retryDelays, true, List.of());
    }

    private SpiToolRegistry(ToolEnvironment environment, ClassLoader classLoader,
                            long[] retryDelays, boolean warmUpNow, List<ToolProvider> given) {
        this.retryDelays = retryDelays;
        this.environment = environment;
        List<ToolProvider> discovered = new ArrayList<>();
        for (ToolProvider provider : ServiceLoader.load(ToolProvider.class, classLoader)) {
            discovered.add(provider);
        }
        this.classpathProviders = List.copyOf(discovered);
        Set<String> taken = new LinkedHashSet<>();
        discovered.forEach(provider -> taken.addAll(namesBeforeBinding(provider)));
        // The program's own, beside the classpath's: one name is one tool.
        for (ToolProvider provider : given) {
            for (String name : provider.toolNames()) {
                if (!taken.add(name)) {
                    throw new IllegalArgumentException("There is a tool named '" + name
                            + "' already: give the program's tool another name");
                }
            }
            provider.bind(environment);
            boundProviders.add(provider);
            discovered.add(provider);
        }
        this.providers = List.copyOf(discovered);

        log.info("SpiToolRegistry: {} tool provider(s) on the classpath, {} of the program",
                classpathProviders.size(), given.size());
        if (warmUpNow) warmUp();
    }

    /**
     * The names a provider with fixed names gives before it is bound. One that cannot say yet — a provider
     * of names it learns from a service — claims none here.
     */
    private static Set<String> namesBeforeBinding(ToolProvider provider) {
        try {
            return provider.toolNames();
        } catch (RuntimeException e) {
            return Set.of();
        }
    }

    /**
     * Binds the classpath's providers, once. Returns when the first round has had its
     * moment — see {@link #FIRST_ROUND_GRACE_MS} — not when every provider is
     * ready. Calling it twice does nothing the second time.
     */
    public void warmUp() {
        if (!warmedUp.compareAndSet(false, true)) return;
        startWarmUp();
        awaitFirstRound();
    }

    /**
     * Binds every provider off the caller's thread, one virtual thread each.
     *
     * <p>Binding can be slow and can fail for reasons that pass, such as a
     * container runtime still starting; so each provider gets a few attempts
     * with a widening gap instead of one on the caller's thread.
     */
    private void startWarmUp() {
        this.firstRound = new CountDownLatch(classpathProviders.size());
        for (ToolProvider provider : classpathProviders) {
            Thread worker = Thread.ofVirtual()
                    .name("tool-warmup-" + provider.getClass().getSimpleName())
                    .start(inTheCallersScope(() -> bindWithRetries(provider)));
            warmUpThreads.add(worker);
        }
    }

    /**
     * {@code body} handed the scope bound on the calling thread — the start-up scope where the runtime starts
     * the warm-up — handed over explicitly, not left to what a thread inherits: a provider that lists a namespace's store while it binds
     * lists the one the start works in. Where the caller has no binding, the threads have none either: the
     * home scope on a host with one, and on a strict host no namespace at all, so what needs one fails rather
     * than picking one.
     */
    private Runnable inTheCallersScope(Runnable body) {
        return Optional.ofNullable(environment).flatMap(env -> env.find(ScopeSupplier.class))
                .filter(ThreadBoundScopeSupplier.class::isInstance).map(ThreadBoundScopeSupplier.class::cast)
                .filter(ThreadBoundScopeSupplier::isBound)
                .map(scope -> scope.wrap(body))
                .orElse(body);
    }

    /**
     * Waits for the first attempt of every provider, but not for long. What is
     * ready by then is ready when the warm-up call returns; the rest arrives
     * while the application is already serving.
     */
    private void awaitFirstRound() {
        try {
            if (!firstRound.await(FIRST_ROUND_GRACE_MS, TimeUnit.MILLISECONDS)) {
                log.info("SpiToolRegistry: {} provider(s) still warming up — they join when ready",
                        firstRound.getCount());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * One provider's attempts, until its bind goes through or the attempts run out. A provider that binds
     * and says it is unavailable is not tried again: what it lacks is configuration, said to the agent
     * that names its tool.
     */
    private void bindWithRetries(ToolProvider provider) {
        String name = provider.getClass().getSimpleName();
        for (int attempt = 1; attempt <= retryDelays.length + 1; attempt++) {
            try {
                provider.bind(environment);
                boundProviders.add(provider);
                if (attempt > 1) {
                    log.info("ToolProvider {} is bound after {} attempts", name, attempt);
                }
                if (!provider.isAvailable()) {
                    // Quiet: most installations name only some of the tools on the classpath.
                    log.debug("ToolProvider {} reports itself unavailable: {}", name, provider.unavailableBecause());
                }
                return;
            } catch (RuntimeException e) {
                log.warn("ToolProvider {} failed to bind on attempt {}: {}", name, attempt, e.toString());
            } finally {
                if (attempt == 1) firstRound.countDown();
            }
            if (attempt > retryDelays.length) break;
            try {
                Thread.sleep(retryDelays[attempt - 1]);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;                      // close() — stop trying, quietly
            }
        }
        log.warn("ToolProvider {} failed to bind every time — its tools are not offered. "
                + "Fix what it needs and restart, or leave it be if it is not wanted here.", name);
    }

    /**
     * Stops the warm-up and closes the providers that hold something, for a registry that ends before the
     * process does. One that fails to close does not keep the others from closing.
     */
    @Override
    public void close() {
        for (Thread thread : warmUpThreads) {
            thread.interrupt();
        }
        for (ToolProvider provider : providers) {
            if (provider instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    log.warn("{} failed to close: {}", provider.getClass().getSimpleName(), e.toString());
                }
            }
        }
    }

    @Override
    public Set<String> knownToolNames() {
        Set<String> union = new LinkedHashSet<>();
        for (ToolProvider provider : ready()) {
            union.addAll(provider.toolNames());
        }
        return Collections.unmodifiableSet(union);
    }

    @Override
    public List<ConnectionSpec> connectionSpecs() {
        Map<String, ConnectionSpec> byProvider = new LinkedHashMap<>();
        for (ToolProvider provider : ready()) {
            provider.connectionSpec().ifPresent(spec -> byProvider.putIfAbsent(spec.provider(), spec));
        }
        return List.copyOf(byProvider.values());
    }

    @Override
    public Optional<ConnectionSpec> connectionSpecOf(String toolName) {
        return servingProvider(toolName).flatMap(ToolProvider::connectionSpec);
    }

    @Override
    public Set<String> connectionProvidersOf(String toolName) {
        return servingProvider(toolName)
                .map(provider -> provider.connectionSpec().map(spec -> Set.of(spec.provider()))
                        .orElseGet(() -> Set.copyOf(provider.connectionProviders(toolName))))
                .orElse(Set.of());
    }

    @Override
    public Optional<ConnectionTester> connectionTesterOf(String provider) {
        if (provider == null) return Optional.empty();
        for (ToolProvider source : ready()) {
            if (source.connectionSpec().filter(spec -> provider.equals(spec.provider())).isPresent()
                    && source.connectionTester().isPresent()) {
                return source.connectionTester();
            }
        }
        return Optional.empty();
    }

    /**
     * Puts a tool on the caller's account. Innermost of the chain, so an
     * agent that pins {@code account} still reaches it: {@link PinnedParamsTool}
     * writes the pinned value into the arguments on the way in, and this reads
     * it there like any other.
     */
    private Tool bindConnection(Optional<ConnectionSpec> declared, Tool tool, Optional<ToolCallScope> caller) {
        if (declared.isEmpty()) return tool;
        ConnectionSpec spec = declared.get();
        ConnectionResolver lookup = environment == null
                ? ConnectionResolver.none()
                : environment.find(ConnectionResolver.class).orElse(ConnectionResolver.none());
        return ConnectionBoundTool.wrap(tool, spec, lookup, caller);
    }

    @Override
    public Map<String, Set<String>> toolNamesByGroup() {
        // Sorted groups, sorted names — a stable view for catalogs and pickers.
        Map<String, Set<String>> byGroup = new TreeMap<>();
        for (ToolProvider provider : ready()) {
            Set<String> names = provider.toolNames();
            if (names.isEmpty()) continue;
            byGroup.computeIfAbsent(groupOrDefault(provider.group()), g -> new TreeSet<>()).addAll(names);
        }
        return byGroup;
    }

    /**
     * The providers that are ready this moment: bound, and available. One still warming up, or one that
     * gave up, contributes nothing — and contributes again as soon as that changes, because nobody caches
     * this.
     */
    private List<ToolProvider> ready() {
        List<ToolProvider> available = new ArrayList<>(providers.size());
        for (ToolProvider provider : providers) {
            if (boundProviders.contains(provider) && isAvailable(provider)) available.add(provider);
        }
        return available;
    }

    /**
     * Asked on every lookup, so a provider that throws here would take the other providers' tools with it.
     * A provider that cannot say whether it is ready is not ready.
     */
    private static boolean isAvailable(ToolProvider provider) {
        try {
            return provider.isAvailable();
        } catch (RuntimeException e) {
            log.warn("ToolProvider {} threw from isAvailable() — treating it as unavailable: {}",
                    provider.getClass().getSimpleName(), e.toString());
            return false;
        }
    }

    /** The first ready provider that serves {@code toolName}. */
    private Optional<ToolProvider> servingProvider(String toolName) {
        if (toolName == null) return Optional.empty();
        return ready().stream().filter(provider -> provider.toolNames().contains(toolName)).findFirst();
    }

    private static String groupOrDefault(String group) {
        return group == null || group.isBlank() ? ToolProvider.DEFAULT_GROUP : group;
    }

    @Override
    public Map<String, Object> overridesSchema(String toolName) {
        return servingProvider(toolName).flatMap(provider -> provider.overridesSchema(toolName))
                .map(Schema::toMap).orElse(Map.of());
    }

    @Override
    public String subgroupOf(String toolName) {
        return servingProvider(toolName).flatMap(provider -> provider.subgroup(toolName)).orElse(null);
    }

    /**
     * Every provider lets go of what it holds for the session — ready or not,
     * since one that dropped out may still hold something. One that fails is
     * logged and does not keep the others from releasing theirs.
     */
    @Override
    public void releaseSession(SessionId sessionId) {
        for (ToolProvider provider : providers) {
            try {
                provider.releaseSession(sessionId);
            } catch (RuntimeException e) {
                log.warn("ToolProvider {} failed to release session {}: {}",
                        provider.getClass().getSimpleName(), sessionId, e.toString());
            }
        }
    }

    /** What the bound provider that names the tool but says it is unavailable lacks. */
    @Override
    public Optional<String> unavailableBecause(String toolName) {
        for (ToolProvider provider : providers) {
            if (boundProviders.contains(provider) && !isAvailable(provider)
                    && namesBeforeBinding(provider).contains(toolName)) {
                return Optional.of(provider.unavailableBecause());
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<Tool> resolve(ToolBinding binding, Optional<ToolCallScope> caller) {
        if ("run_agent".equals(binding.name())) {
            return Optional.empty();
        }

        // The alias override may point this agent tool at a different registry
        // name (exposed to the LLM under the agent tool's own name).
        String registryName = binding.toolName();
        Optional<ToolProvider> serving = servingProvider(registryName);
        if (serving.isPresent()) {
            ToolProvider provider = serving.get();
            ToolRequest request = caller.map(ToolRequest.of(binding)::withCaller).orElse(ToolRequest.of(binding));
            Optional<Tool> built = provider.create(request);
            if (built.isEmpty() && caller.flatMap(ToolCallScope::userId).isPresent()) {
                log.error("ToolProvider {} claimed '{}' but returned empty on create — tool will be unavailable",
                        provider.getClass().getSimpleName(), registryName);
            } else if (built.isEmpty()) {
                // A tool may need a user, and the session says once per agent that it goes without it.
                log.debug("ToolProvider {} made no '{}' for a caller without a user",
                        provider.getClass().getSimpleName(), registryName);
            }
            Optional<ConnectionSpec> spec = provider.connectionSpec();
            return built.map(tool -> BoundToolResolver.bind(binding, bindConnection(spec, tool, caller)));
        }

        Optional<String> lacking = unavailableBecause(registryName);
        if (lacking.isPresent()) {
            UnavailableToolWarning warning = environment == null ? ownWarning
                    : environment.find(UnavailableToolWarning.class).orElse(ownWarning);
            warning.warnOnce(binding.name(), lacking.get());
            return Optional.empty();
        }
        // Not ours to judge: another source of the runtime may serve the name (fetch_tool_result comes from a
        // plugin). The session says once per agent which bound tools no source serves.
        log.debug("Tool '{}' has no implementation in the tool registry", registryName);
        return Optional.empty();
    }
}
