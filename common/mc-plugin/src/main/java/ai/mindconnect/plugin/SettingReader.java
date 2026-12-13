package ai.mindconnect.plugin;

import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingSource;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The settings of a registry: what plugins declared, what code set, and what the setting source says,
 * read through each setting's parser. A value set from code stands ahead of the source.
 */
final class SettingReader {

    private static final Logger log = LoggerFactory.getLogger(DefaultPluginRegistry.class);

    private final Supplier<Optional<SettingSource>> source;
    /** Values set from code, by key; ahead of every setting source. */
    private final Map<String, Object> values = new ConcurrentHashMap<>();
    /** The settings declared or read, by key, in the order they came up. */
    private final Map<String, Setting<?>> settings = Collections.synchronizedMap(new LinkedHashMap<>());
    private final Map<String, String> declaredBy = new ConcurrentHashMap<>();
    /** The former keys and values a setting was read under, each told once. */
    private final Set<String> warnedFormerSettings = ConcurrentHashMap.newKeySet();

    SettingReader(Supplier<Optional<SettingSource>> source) {
        this.source = source;
    }

    /** Notes that {@code plugin} declares the setting, unless one of its key is known already. */
    void declare(Setting<?> setting, String plugin) {
        if (settings.putIfAbsent(setting.key(), setting) == null) {
            declaredBy.put(setting.key(), plugin);
        }
    }

    <T> T setting(Setting<T> setting) {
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

    <T> Optional<T> findSetting(Setting<T> setting) {
        settings.putIfAbsent(setting.key(), setting);
        return read(setting).or(() -> Optional.ofNullable(setting.defaultValue()));
    }

    <T> void set(Setting<T> setting, T value) {
        settings.putIfAbsent(setting.key(), setting);
        values.put(setting.key(), value);
    }

    List<Setting<?>> settings() {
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
        SettingSource from = source.get().orElse(key -> Optional.empty());
        for (String key : setting.keys()) {
            Optional<String> text = from.get(key);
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
    List<String> problems() {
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
    List<String> unknownKeys() {
        Set<String> known = new LinkedHashSet<>();
        settings().forEach(setting -> known.addAll(setting.keys()));
        return source.get().map(SettingSource::keys).orElse(Set.of()).stream()
                .filter(key -> !known.contains(key)).sorted().toList();
    }
}
