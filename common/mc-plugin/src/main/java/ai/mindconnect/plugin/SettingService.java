package ai.mindconnect.plugin;

import java.util.List;

/**
 * Reads and sets typed settings: records marked with {@link SettingPrefix}, each component read under
 * {@code <prefix>[.<name>].<component-in-kebab-case>} from what the program set and from the
 * registry's {@link ai.mindconnect.plugin.SettingSource}. The registry provides it:
 * {@code registry.get(SettingService.class)}.
 *
 * <p>A named lookup falls back component by component: {@code <prefix>.<name>.<component>}, then
 * {@code <prefix>.<component>}, then its {@link Formerly former} keys, then its {@link DefaultValue},
 * else {@code null} ({@code 0} or {@code false} for a primitive). So
 * {@code get(PersistenceSetting.class, "llm-traces")} is what {@code persistence.llm-traces.kind} says,
 * else what {@code persistence.kind} says for every store. A record checks what it requires in its
 * compact constructor.
 *
 * <p>Component types: {@code String}, {@code int}, {@code long}, {@code boolean}, {@code Duration},
 * {@code Path}, an enum (case and {@code -} for {@code _} do not matter), {@link Secret} and
 * {@code List<String>} (comma-separated). Records do not nest.
 */
public interface SettingService {

    /** The unnamed setting of {@code type}, e.g. {@code persistence.kind}. */
    default <T> T get(Class<T> type) {
        return get(type, null);
    }

    /** The setting of {@code type} for {@code name}, falling back to the unnamed one component by component. */
    <T> T get(Class<T> type, String name);

    /** Sets every component of {@code value} that is not {@code null}, unnamed, ahead of every setting source. */
    default void set(Object value) {
        set(null, value);
    }

    /** Sets every component of {@code value} that is not {@code null} for {@code name}, ahead of every setting source. */
    void set(String name, Object value);

    /**
     * Every setting {@code type} is read under for {@code name} ({@code null} for none), in the order
     * they are asked; reading them declares them, so they show in {@link PluginRegistry#settings()}.
     */
    List<Setting<?>> settings(Class<?> type, String name);

    /** The typed settings of {@code registry}'s values and setting source. */
    static SettingService of(PluginRegistry registry) {
        return new RegistrySettingService(registry);
    }
}
