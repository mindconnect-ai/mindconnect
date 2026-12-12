package ai.mindconnect.plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
    private final Set<Class<? extends Plugin>> required = new LinkedHashSet<>();
    private final ServiceMaker serviceMaker = new ServiceMaker();
    /** Which plugin provided each service, to say at the start which one a later one replaced. */
    private final Map<Class<?>, String> providedBy = new ConcurrentHashMap<>();
    private final List<String> replaced = new CopyOnWriteArrayList<>();
    /** Values set from code, by key; ahead of every setting source. */
    private final Map<String, Object> values = new ConcurrentHashMap<>();
    /** The plugin whose install runs now; {@code null} for what the host does around them. */
    private String installing;
    private final Map<Class<?>, List<Entry<Object>>> contributions = new ConcurrentHashMap<>();
    private final Map<String, Hooks> hooks = new ConcurrentHashMap<>();
    /** The settings declared or read, by key, in the order they came up. */
    private final Map<String, Setting<?>> settings = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> declaredBy = new ConcurrentHashMap<>();

    /** The former keys and values a setting was read under, each told once. */
    private final Set<String> warnedFormerSettings = ConcurrentHashMap.newKeySet();
    private boolean started;
    private boolean workStarted;

    /** Offers the typed settings on its own values and setting source, unless a host provides others. */
    public DefaultPluginRegistry() {
        serviceMaker.provideDefault(SettingService.class, () -> new RegistrySettingService(this));
    }

    @Override
    public synchronized PluginRegistry install(Plugin plugin) {
        if (started) {
            throw new IllegalStateException("Registry already started; cannot install " + plugin.name());
        }
        for (Class<? extends Plugin> dependency : plugin.dependsOn()) {
            if (plugins.values().stream().noneMatch(dependency::isInstance)) {
                throw new IllegalStateException(
                        plugin.name() + " needs " + dependency.getSimpleName() + " to be installed first");
            }
        }
        Map<String, Plugin> added = new LinkedHashMap<>(plugins);
        added.put(plugin.name(), plugin);
        plugins = added;
        for (Setting<?> setting : plugin.settings()) {
            if (settings.putIfAbsent(setting.key(), setting) == null) {
                declaredBy.put(setting.key(), plugin.name());
            }
        }
        String outer = installing;
        installing = plugin.name();
        try {
            plugin.install(this);
        } finally {
            installing = outer;
        }
        return this;
    }

    @Override
    public <P extends Plugin> P plugin(Class<P> type) {
        return plugins.values().stream().filter(type::isInstance).map(type::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException("Plugin not installed: " + type.getSimpleName()));
    }

    @Override
    public synchronized void require(Class<? extends Plugin> type) {
        required.add(type);
    }

    @Override
    public <T> void provide(Class<T> type, Supplier<? extends T> factory) {
        String by = installing != null ? installing : "the host";
        String before = providedBy.put(type, by);
        if (serviceMaker.chosen(type) && before != null && !before.equals(by)) {
            replaced.add(type.getSimpleName() + " from " + by + " in place of the one from " + before);
        }
        serviceMaker.provide(type, factory);
    }

    @Override
    public <T> void provideDefault(Class<T> type, Supplier<? extends T> factory) {
        serviceMaker.provideDefault(type, factory);
    }

    @Override
    public <T> void decorate(Class<T> type, UnaryOperator<T> decorator) {
        serviceMaker.decorate(type, service -> decorator.apply(type.cast(service)));
    }

    @Override
    public boolean provides(Class<?> type) {
        return serviceMaker.provides(type);
    }

    @Override
    public <T> T get(Class<T> type) {
        return find(type).orElseThrow(() -> new IllegalStateException("No service provided: " + type.getName()));
    }

    @Override
    public <T> Optional<T> find(Class<T> type) {
        return serviceMaker.find(type);
    }

    @Override
    public <T> Supplier<T> supplier(Class<T> type) {
        return () -> get(type);
    }

    @Override
    public <T> T setting(Setting<T> setting) {
        settings.putIfAbsent(setting.key(), setting);
        Optional<T> set = read(setting);
        if (set.isPresent()) {
            return set.get();
        }
        if (setting.defaultValue() == null) {
            throw new IllegalStateException(notSet(setting));
        }
        return setting.defaultValue();
    }

    @Override
    public <T> Optional<T> findSetting(Setting<T> setting) {
        settings.putIfAbsent(setting.key(), setting);
        return read(setting).or(() -> Optional.ofNullable(setting.defaultValue()));
    }

    @Override
    public <T> void set(Setting<T> setting, T value) {
        settings.putIfAbsent(setting.key(), setting);
        values.put(setting.key(), value);
    }

    @Override
    public List<Setting<?>> settings() {
        synchronized (settings) {
            return List.copyOf(settings.values());
        }
    }

    /** What is set for it, read; empty when nothing is. */
    @SuppressWarnings("unchecked")
    private <T> Optional<T> read(Setting<T> setting) {
        if (values.containsKey(setting.key())) {
            return Optional.of((T) values.get(setting.key()));
        }
        SettingSource source = find(SettingSource.class).orElse(key -> Optional.empty());
        for (String key : setting.keys()) {
            Optional<String> text = source.get(key);
            if (text.isPresent()) {
                if (setting.formerKeys().contains(key)) {
                    warnOnce(key, "Setting " + key + " is set under the key it had before; use " + setting.key());
                }
                String value = setting.currentValueOf(text.get()).map(current -> {
                    warnOnce(key + "=" + text.get(), "Setting " + key + " is '" + text.get().strip()
                            + "', a value it had before; use '" + current + "'");
                    return current;
                }).orElse(text.get());
                try {
                    return Optional.of(setting.parser().apply(value));
                } catch (IllegalArgumentException e) {
                    throw new IllegalStateException("Setting " + key + " is '" + text.get() + "': "
                            + e.getMessage());
                }
            }
        }
        return Optional.empty();
    }

    /** Tells once per key or value, whoever reads the setting how often, that a former one is used. */
    private void warnOnce(String what, String message) {
        if (warnedFormerSettings.add(what)) {
            log.warn(message);
        }
    }

    private static String notSet(Setting<?> setting) {
        return "Setting " + String.join(" or ", setting.keys()) + " is not set"
                + (setting.description() == null || setting.description().isBlank()
                        ? "" : " (" + setting.description() + ")");
    }

    /** What is wrong with the settings as they stand, each problem with the plugin it is one for. */
    private List<String> settingProblems() {
        List<String> problems = new ArrayList<>();
        for (Setting<?> setting : settings()) {
            String plugin = declaredBy.get(setting.key());
            String whose = plugin == null ? "" : plugin + ": ";
            try {
                if (read(setting).isEmpty() && setting.required()) {
                    problems.add(whose + notSet(setting));
                }
            } catch (IllegalStateException e) {
                problems.add(whose + e.getMessage());
            }
        }
        return problems;
    }

    /** The keys that are set and that no plugin knows: a misspelt key sets nothing, and nobody is told. */
    private List<String> unknownSettingKeys() {
        Set<String> known = new LinkedHashSet<>();
        settings().forEach(setting -> known.addAll(setting.keys()));
        return find(SettingSource.class).map(SettingSource::keys).orElse(Set.of()).stream()
                .filter(key -> !known.contains(key)).sorted().toList();
    }

    @Override
    public <T> void contribute(Class<T> type, T contribution, int order) {
        insert(contributions.computeIfAbsent(type, key -> new CopyOnWriteArrayList<>()), contribution, order);
    }

    @Override
    public <T> List<T> all(Class<T> type) {
        return contributions.getOrDefault(type, List.of()).stream().map(entry -> type.cast(entry.value())).toList();
    }

    /**
     * Puts {@code value} behind every entry of its order or a lower one: the list stays sorted by order,
     * and of one order by when each came, without a sort that would have to be stable.
     */
    private static <T> void insert(List<Entry<T>> entries, T value, int order) {
        synchronized (entries) {
            int at = entries.size();
            while (at > 0 && entries.get(at - 1).order() > order) {
                at--;
            }
            entries.add(at, new Entry<>(value, order));
        }
    }

    @Override
    public <C, R> void before(HookPoint<C, R> point, BeforeHook<C, R> hook, int order) {
        insert(hooksAt(point).before, hook, order);
    }

    @Override
    public <C, R> void after(HookPoint<C, R> point, AfterHook<C, R> hook, int order) {
        insert(hooksAt(point).after, hook, order);
    }

    @Override
    public <C, R> void around(HookPoint<C, R> point, AroundHook<C, R> hook, int order) {
        insert(hooksAt(point).around, hook, order);
    }

    @Override
    public <C, R> void listen(HookPoint<C, R> point, BiConsumer<C, R> listener) {
        hooksAt(point).listeners.add(listener);
    }

    private Hooks hooksAt(HookPoint<?, ?> point) {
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
    public synchronized void start() {
        for (Class<? extends Plugin> type : required) {
            if (plugins.values().stream().noneMatch(type::isInstance)) {
                throw new IllegalStateException("Required plugin is not installed: " + type.getSimpleName());
            }
        }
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
        replaced.forEach(line -> log.info("Service {}", line));
        List<String> problems = settingProblems();
        if (!problems.isEmpty()) {
            throw new IllegalStateException("The settings do not let the host start: "
                    + String.join("; ", problems));
        }
        // Said, not refused: a key left over from a plugin that is no longer installed harms nobody.
        List<String> unknown = unknownSettingKeys();
        if (!unknown.isEmpty()) {
            log.warn("Settings no installed plugin reads: {}", String.join(", ", unknown));
        }
        if (!started) {
            plugins.values().forEach(Plugin::start);
            started = true;
        }
    }

    @Override
    public synchronized void startWork() {
        if (!started) {
            throw new IllegalStateException("The registry has not started: its plugins cannot take up their work");
        }
        if (!workStarted) {
            workStarted = true;
            plugins.values().forEach(Plugin::startWork);
        }
    }

    @Override
    public synchronized void close() {
        List<Plugin> reversed = new ArrayList<>(plugins.values());
        Collections.reverse(reversed);
        for (Plugin plugin : reversed) {
            try {
                plugin.close();
            } catch (RuntimeException e) {
                // One plugin that cannot close must not keep the others open.
                log.warn("Closing plugin {} failed: {}", plugin.name(), e.toString());
            }
        }
    }
}
