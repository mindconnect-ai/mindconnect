package ai.mindconnect.plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ai.mindconnect.plugin.hook.AfterHook;
import ai.mindconnect.plugin.hook.AroundHook;
import ai.mindconnect.plugin.hook.BeforeHook;
import ai.mindconnect.plugin.hook.BeforeOutcome;
import ai.mindconnect.plugin.hook.HookPoint;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.plugin.setting.SettingSource;

/**
 * {@link PluginRegistry} in memory, for one process. Installing is one
 * thread's business while the host comes up; running hooks and looking up
 * services is safe from any thread afterwards.
 */
public final class DefaultPluginRegistry implements PluginRegistry {

    private static final Logger log = LoggerFactory.getLogger(DefaultPluginRegistry.class);

    /** A contribution or a hook with the order it stands at. */
    private record Entry<T>(T value, int order) {

        /**
         * Puts {@code value} behind every entry of its order or a lower one: the list stays sorted by order,
         * and of one order by when each came, without a sort that would have to be stable.
         */
        static <T> void insert(List<Entry<T>> entries, T value, int order) {
            synchronized (entries) {
                int at = entries.size();
                while (at > 0 && entries.get(at - 1).order() > order) {
                    at--;
                }
                entries.add(at, new Entry<>(value, order));
            }
        }
    }

    /** What is registered at one hook point, each kind in its order; the listeners in the order registered. */
    private static final class Hooks {
        private final List<Entry<BeforeHook<?, ?>>> before = new CopyOnWriteArrayList<>();
        private final List<Entry<AfterHook<?, ?>>> after = new CopyOnWriteArrayList<>();
        private final List<Entry<AroundHook<?, ?>>> around = new CopyOnWriteArrayList<>();
        private final List<BiConsumer<?, ?>> listeners = new CopyOnWriteArrayList<>();
    }

    /** In installation order; replaced by each install and never changed, so it is read without a lock. */
    private volatile Map<String, Plugin> plugins = Map.of();
    private final ServiceMaker serviceMaker = new ServiceMaker();
    /** Who provides each service, and whose the registry makes it with. */
    private final Providers providers = new Providers();
    /** The plugins added and not installed yet: of one name, one is installed. */
    private final Alternatives alternatives = new Alternatives();
    /** Whether a plugin was added and is not installed yet: read without the lock on every look-up. */
    private volatile boolean waiting;
    /** The plugin whose install runs now; {@code null} for what the host does around them. */
    private Plugin installing;
    /** Whether the plugin installing now is the runtime's own or one found, rather than the host's. */
    private boolean installingBuiltIn;
    /** Whether the listeners of {@link RegistryHook#INSTALL} are being told: they only observe. */
    private boolean observing;
    private final Map<Class<?>, List<Entry<Object>>> contributions = new ConcurrentHashMap<>();
    private final Map<String, Hooks> hooks = new ConcurrentHashMap<>();
    private final SettingReader settingReader = new SettingReader(() -> serviceMaker.find(SettingSource.class));
    /** Where the registry stands: plugins are installed while it is {@code ADDING}, and nowhere else. */
    private State state = State.ADDING;

    private enum State { ADDING, STARTING, STARTED, CLOSED }

    /** Offers the typed settings on its own values and setting source, unless a host provides others. */
    public DefaultPluginRegistry() {
        serviceMaker.provideDefault(SettingService.class, () -> new RegistrySettingService(this));
    }

    @Override
    public PluginRegistry install(Plugin plugin) {
        // One a plugin installs inside its own install is of the same hand.
        return add(plugin, installing == null || !installingBuiltIn);
    }

    @Override
    public PluginRegistry installBuiltIn(Plugin plugin) {
        return add(plugin, false);
    }

    /**
     * Adds a plugin; it is installed, one of each name, once something is asked of the registry or it starts. One
     * a plugin installs inside its own install is installed at once.
     */
    private synchronized PluginRegistry add(Plugin plugin, boolean host) {
        requireNotObserving();
        if (state != State.ADDING) {
            throw new IllegalStateException("Registry already started; cannot install " + plugin.name());
        }
        if (installing != null) {
            if (!plugins.containsKey(plugin.name())) {
                installNow(plugin, !host);
            }
        } else {
            alternatives.add(plugin, host);
            waiting = true;
        }
        return this;
    }

    @Override
    public synchronized void preferPlugin(String name, String implementation) {
        if (state != State.ADDING) {
            throw new IllegalStateException("Registry already started; cannot prefer " + name);
        }
        alternatives.prefer(name, implementation);
    }

    private void installNow(Plugin plugin, boolean builtIn) {
        Map<String, Plugin> added = new LinkedHashMap<>(plugins);
        added.put(plugin.name(), plugin);
        plugins = added;
        plugin.settings().forEach(setting -> settingReader.declare(setting, plugin.name()));
        Plugin outer = installing;
        boolean outerBuiltIn = installingBuiltIn;
        boolean outerObserving = observing;
        installing = plugin;
        installingBuiltIn = builtIn;
        try {
            run(RegistryHook.INSTALL, plugin, installed -> {
                installed.install(this);
                // What is told about the install from here on only observes it.
                observing = true;
                return null;
            });
        } finally {
            installing = outer;
            installingBuiltIn = outerBuiltIn;
            observing = outerObserving;
        }
    }

    /** A listener of {@link RegistryHook#INSTALL} observes: it registers nothing. */
    private void requireNotObserving() {
        if (observing) {
            throw new IllegalStateException("A listener of " + RegistryHook.INSTALL.name()
                    + " only observes: it may not install, provide, contribute or hook");
        }
    }

    /**
     * A plugin looks up nothing while it installs, but its settings: what another plugin provides may be
     * installed after it. Its factories and hooks ask, once every plugin is installed.
     */
    private void requireNotInstalling(Class<?> type) {
        if (waiting) {
            synchronized (this) {
                // What waits is installed before anything is asked: one of each name, whatever the order added.
                while (installing == null && alternatives.waiting()) {
                    alternatives.choose().forEach(added -> installNow(added.plugin(), !added.host()));
                }
                waiting = installing != null && alternatives.waiting();
            }
        }
        if (installing != null && type != SettingService.class && type != SettingSource.class) {
            throw new IllegalStateException("Plugin " + installing.name() + " looks up " + type.getSimpleName()
                    + " while it installs; ask for it in a factory or a hook of " + RegistryHook.START.name()
                    + ", once every plugin is installed");
        }
    }

    @Override
    public <P extends Plugin> P plugin(Class<P> type) {
        requireNotInstalling(type);
        return plugins.values().stream().filter(type::isInstance).map(type::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException("Plugin not installed: " + type.getSimpleName()));
    }

    @Override
    public synchronized <T> void provide(Class<T> type, Supplier<? extends T> factory) {
        requireNotObserving();
        providers.provide(type, installing != null ? installing.name() : "the host", installing == null || !installingBuiltIn,
                factory).ifPresent(made -> serviceMaker.provide(type, made));
    }

    @Override
    public synchronized <T> void provideDefault(Class<T> type, Supplier<? extends T> factory) {
        requireNotObserving();
        if (providers.provideDefault(type, installing != null ? installing.name() : "the host", factory)) {
            serviceMaker.provideDefault(type, factory);
        }
    }

    @Override
    public <T> void decorate(Class<T> type, UnaryOperator<T> decorator) {
        requireNotObserving();
        serviceMaker.decorate(type, service -> decorator.apply(type.cast(service)));
    }

    @Override
    public boolean provides(Class<?> type) {
        requireNotInstalling(type);
        return serviceMaker.provides(type);
    }

    @Override
    public <T> T get(Class<T> type) {
        return find(type).orElseThrow(() -> new IllegalStateException("No service provided: " + type.getName()));
    }

    @Override
    public <T> Optional<T> find(Class<T> type) {
        requireNotInstalling(type);
        return serviceMaker.find(type);
    }

    @Override
    public <T> Supplier<T> supplier(Class<T> type) {
        return () -> get(type);
    }

    @Override
    public <T> T setting(Setting<T> setting) {
        requireNotInstalling(SettingService.class);
        return settingReader.setting(setting);
    }

    @Override
    public <T> Optional<T> findSetting(Setting<T> setting) {
        requireNotInstalling(SettingService.class);
        return settingReader.findSetting(setting);
    }

    @Override
    public <T> void set(Setting<T> setting, T value) {
        settingReader.set(setting, value);
    }

    @Override
    public List<Setting<?>> settings() {
        requireNotInstalling(SettingService.class);
        return settingReader.settings();
    }

    @Override
    public <T> void contribute(Class<T> type, T contribution, int order) {
        requireNotObserving();
        Entry.insert(contributions.computeIfAbsent(type, key -> new CopyOnWriteArrayList<>()), contribution, order);
    }

    @Override
    public <T> List<T> all(Class<T> type) {
        requireNotInstalling(type);
        return contributions.getOrDefault(type, List.of()).stream().map(entry -> type.cast(entry.value())).toList();
    }

    @Override
    public <C, R> void before(HookPoint<C, R> point, BeforeHook<C, R> hook, int order) {
        Entry.insert(hooksAt(point, true).before, hook, order);
    }

    @Override
    public <C, R> void after(HookPoint<C, R> point, AfterHook<C, R> hook, int order) {
        Entry.insert(hooksAt(point, true).after, hook, order);
    }

    @Override
    public <C, R> void around(HookPoint<C, R> point, AroundHook<C, R> hook, int order) {
        Entry.insert(hooksAt(point, true).around, hook, order);
    }

    @Override
    public <C, R> void listen(HookPoint<C, R> point, BiConsumer<C, R> listener) {
        hooksAt(point, false).listeners.add(listener);
    }

    /**
     * The hooks of a point, to register one; every point but {@link RegistryHook#INSTALL}, which is only observed,
     * takes a hook that steps in.
     */
    private Hooks hooksAt(HookPoint<?, ?> point, boolean stepsIn) {
        requireNotObserving();
        if (stepsIn && point.name().equals(RegistryHook.INSTALL.name())) {
            throw new IllegalArgumentException(RegistryHook.INSTALL.name() + " is only observed: listen to it");
        }
        return hooks.computeIfAbsent(point.name(), name -> new Hooks());
    }

    /*
     * The casts: a point's name is its identity, its type parameters exist
     * only at compile time. Hooks registered through a HookPoint<C, R> are
     * hooks for C and R, as long as a module declares each name once.
     */
    @Override
    @SuppressWarnings("unchecked")
    public <C, R> R run(HookPoint<C, R> point, C context, Function<C, R> work) {
        requireNotInstalling(SettingService.class);
        Hooks registered = hooks.get(point.name());
        if (registered == null) {
            return work.apply(context);
        }

        C passed = context;
        R result = null;
        boolean stopped = false;
        for (Entry<BeforeHook<?, ?>> hook : registered.before) {
            switch (((BeforeHook<C, R>) hook.value()).before(passed)) {
                case BeforeOutcome.Proceed<C, R> proceed -> passed = proceed.context();
                case BeforeOutcome.Stop<C, R> stop -> {
                    result = stop.result();
                    stopped = true;
                }
            }
            if (stopped) {
                break;
            }
        }

        if (!stopped) {
            Function<C, R> wrapped = work;
            for (int i = registered.around.size() - 1; i >= 0; i--) {
                AroundHook<C, R> hook = (AroundHook<C, R>) registered.around.get(i).value();
                Function<C, R> next = wrapped;
                wrapped = input -> hook.around(input, next);
            }
            result = wrapped.apply(passed);
            for (int i = registered.after.size() - 1; i >= 0; i--) {
                result = ((AfterHook<C, R>) registered.after.get(i).value()).after(passed, result);
            }
        }

        for (BiConsumer<?, ?> listener : registered.listeners) {
            try {
                ((BiConsumer<C, R>) listener).accept(passed, result);
            } catch (RuntimeException e) {
                // Observation never breaks the run; what is lost is one
                // listener's record of it, and that is said here.
                log.warn("A listener at {} failed: {}", point.name(), e.toString());
            }
        }
        return result;
    }

    @Override
    public void start() {
        requireNotInstalling(PluginRegistry.class);
        synchronized (this) {
            if (state == State.STARTED) {
                return;
            }
            if (state != State.ADDING) {
                throw new IllegalStateException(state == State.CLOSED ? "The registry is closed: it does not start again"
                        : "The registry is starting: a hook of " + RegistryHook.START.name() + " cannot start it");
            }
            state = State.STARTING;
        }
        try {
            check();
            run(RegistryHook.START, this, started -> null);
        } catch (RuntimeException | Error e) {
            // What already started stops again: a registry is started whole or closed.
            close();
            throw e;
        }
        synchronized (this) {
            state = State.STARTED;
        }
    }

    /** That every required service and setting is there, all of them at once. */
    private void check() {
        // All of them at once: an operator who is told one missing service
        // per start fixes a configuration five times.
        List<String> missing = new ArrayList<>();
        for (Plugin plugin : plugins.values()) {
            for (Class<?> service : plugin.requires()) {
                if (!serviceMaker.provides(service)) {
                    missing.add(plugin.name() + " needs " + service.getSimpleName());
                }
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No plugin provides a required service: "
                    + missing.stream().collect(Collectors.joining("; ")));
        }
        // Said once, where it is decided: which plugin's service another plugin's took the place of.
        alternatives.leftOut().forEach(line -> log.info("{}", line));
        providers.replaced().forEach(line -> log.info("Service {}", line));
        List<String> conflicts = new ArrayList<>(alternatives.conflicts());
        conflicts.addAll(providers.conflicts());
        if (!conflicts.isEmpty()) {
            throw new IllegalStateException(Providers.joined(conflicts));
        }
        List<String> problems = settingReader.problems();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("The settings do not let the host start: "
                    + String.join("; ", problems));
        }
        // Said, not refused: a key left over from a plugin that is no longer installed harms nobody.
        List<String> unknown = settingReader.unknownKeys();
        if (!unknown.isEmpty()) {
            log.warn("Settings no installed plugin reads: {}", String.join(", ", unknown));
        }
    }

    /*
     * Not run(): one hook that cannot close must not keep the others open. In run's order all the same — the
     * before-hooks in order, the after-hooks in reverse — and the listeners told.
     */
    @Override
    @SuppressWarnings("unchecked")
    public void close() {
        requireNotInstalling(SettingService.class);
        synchronized (this) {
            if (state == State.CLOSED) {
                return;
            }
            state = State.CLOSED;
        }
        Hooks registered = hooks.get(RegistryHook.CLOSE.name());
        if (registered == null) {
            return;
        }
        List<Runnable> steps = new ArrayList<>();
        registered.before.forEach(hook -> steps.add(() -> ((BeforeHook<PluginRegistry, Void>) hook.value()).before(this)));
        List<Entry<AfterHook<?, ?>>> after = new ArrayList<>(registered.after);
        Collections.reverse(after);
        after.forEach(hook -> steps.add(() -> ((AfterHook<PluginRegistry, Void>) hook.value()).after(this, null)));
        registered.listeners.forEach(listener -> steps.add(() -> ((BiConsumer<PluginRegistry, Void>) listener).accept(this, null)));
        for (Runnable step : steps) {
            try {
                step.run();
            } catch (RuntimeException e) {
                log.warn("Closing failed at {}: {}", RegistryHook.CLOSE.name(), e.toString());
            }
        }
    }
}
