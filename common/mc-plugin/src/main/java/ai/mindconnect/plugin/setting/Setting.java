package ai.mindconnect.plugin.setting;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import ai.mindconnect.plugin.Plugin;

/**
 * One named value of the installation that a plugin reads instead of being
 * handed it: where things are kept, how long a step may take. A plugin
 * declares the settings it reads ({@link Plugin#settings()}), so that the
 * host can say which exist, check them once when it starts and tell a
 * misspelt key from a known one.
 *
 * <p>A setting has a default or it is required — with one exception: a
 * setting only one case needs, or whose absence has a meaning, is
 * {@link #whenNeeded()}, not checked at the start, an error where it is read
 * with {@code setting} and missing, and read as {@code Optional} with
 * {@code findSetting} where unset means something.
 *
 * <p>A setting can stand in for a shared one ({@link #sharedWith}): it is its
 * own value where one is set and the shared one's otherwise.
 *
 * <p>A setting that was renamed keeps its earlier key working for a release: the key
 * it was {@link #formerly formerly} set under is read where its own is not, before the
 * shared ones, and a value it {@link #formerValue formerly} had is read as the value
 * that took its place; the host says once which key and value to use instead.
 *
 * <p>Values are text, numbers, switches, paths and durations. An object — a data
 * source, a clock — is a service of the registry, not a setting.
 *
 * @param key          the name it is set under, e.g. {@code agent.trace.max-per-session}
 * @param description  what it decides, for whoever sets it
 * @param parser       turns the text that was set into the value; throws
 *                     {@link IllegalArgumentException} for text it cannot read
 * @param defaultValue the value when nothing is set; {@code null} for none
 * @param sharedKeys   the keys asked, in order, when {@code key} is not set
 * @param required     whether the host must not start without a value
 * @param secret       whether its value — a key, a password, a token — is never shown: whoever lists
 *                     the settings says that it is set, not what it is
 * @param formerKeys   the keys it was set under before it was renamed, asked after {@code key} and
 *                     before the shared ones
 * @param formerValues values it had before, in lower case, each with the value that took its place
 */
public record Setting<T>(String key, String description, Function<String, T> parser, T defaultValue,
                         List<String> sharedKeys, boolean required, boolean secret, List<String> formerKeys,
                         Map<String, String> formerValues) {

    public Setting {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("A setting needs a key");
        }
        sharedKeys = List.copyOf(sharedKeys);
        formerKeys = List.copyOf(formerKeys);
        formerValues = Map.copyOf(formerValues);
    }

    /** A required setting read with {@code parser}. */
    public static <T> Setting<T> of(String key, String description, Function<String, T> parser) {
        return new Setting<>(key, description, parser, null, List.of(), true, false, List.of(), Map.of());
    }

    public static Setting<String> text(String key, String description) {
        return of(key, description, Function.identity());
    }

    public static Setting<Integer> number(String key, String description) {
        return of(key, description, text -> {
            try {
                return Integer.valueOf(text.strip());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("not a whole number");
            }
        });
    }

    /** {@code true} or {@code false}, in any case; anything else is refused rather than read as off. */
    public static Setting<Boolean> flag(String key, String description) {
        return of(key, description, text -> switch (text.strip().toLowerCase(Locale.ROOT)) {
            case "true" -> Boolean.TRUE;
            case "false" -> Boolean.FALSE;
            default -> throw new IllegalArgumentException("neither true nor false");
        });
    }

    /** A comma-separated list, each entry stripped, blank entries left out. */
    public static Setting<List<String>> list(String key, String description) {
        return of(key, description, text -> Arrays.stream(text.split(",")).map(String::strip)
                .filter(part -> !part.isEmpty()).toList());
    }

    public static Setting<Path> path(String key, String description) {
        return of(key, description, text -> Path.of(text.strip()));
    }

    /**
     * {@code PT10M}, or as properties are often written: {@code 10m}, {@code 20s}, {@code 500ms}, {@code 1h},
     * {@code 1d}; a number without a unit is milliseconds, as Spring reads it, so {@code 0} is zero.
     */
    public static Setting<Duration> duration(String key, String description) {
        return of(key, description, text -> {
            String value = text.strip().toLowerCase(Locale.ROOT);
            try {
                if (value.startsWith("p") || value.startsWith("-p")) {
                    return Duration.parse(value.toUpperCase(Locale.ROOT));
                }
                if (value.matches("-?\\d+")) {
                    return Duration.ofMillis(Long.parseLong(value));
                }
                if (value.endsWith("ms")) {
                    return Duration.ofMillis(Long.parseLong(value.substring(0, value.length() - 2)));
                }
                long amount = Long.parseLong(value.substring(0, value.length() - 1));
                return switch (value.charAt(value.length() - 1)) {
                    case 's' -> Duration.ofSeconds(amount);
                    case 'm' -> Duration.ofMinutes(amount);
                    case 'h' -> Duration.ofHours(amount);
                    case 'd' -> Duration.ofDays(amount);
                    default -> throw new IllegalArgumentException("not a duration");
                };
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("not a duration, such as PT10M or 10m");
            }
        });
    }

    /** The same setting with a value for when nothing is set; it is no longer required. */
    public Setting<T> defaultsTo(T value) {
        return new Setting<>(key, description, parser, value, sharedKeys, false, secret, formerKeys, formerValues);
    }

    /** The same setting, also asking {@code sharedKey} when its own key is not set. */
    public Setting<T> sharedWith(String sharedKey) {
        List<String> keys = new ArrayList<>(sharedKeys);
        keys.add(sharedKey);
        return new Setting<>(key, description, parser, defaultValue, keys, required, secret, formerKeys, formerValues);
    }

    /** The same setting, needed in one case only: not checked at the start, an error where it is read and missing. */
    public Setting<T> whenNeeded() {
        return new Setting<>(key, description, parser, defaultValue, sharedKeys, false, secret, formerKeys,
                formerValues);
    }

    /** The same setting, its value a secret that is never shown. */
    public Setting<T> asSecret() {
        return new Setting<>(key, description, parser, defaultValue, sharedKeys, required, true, formerKeys,
                formerValues);
    }

    /** The same setting, also read under {@code formerKey}, the key it had before it was renamed. */
    public Setting<T> formerly(String formerKey) {
        List<String> keys = new ArrayList<>(formerKeys);
        keys.add(formerKey);
        return new Setting<>(key, description, parser, defaultValue, sharedKeys, required, secret, keys,
                formerValues);
    }

    /** The same setting, reading {@code former}, a value it had before, as {@code current}; case does not matter. */
    public Setting<T> formerValue(String former, String current) {
        Map<String, String> values = new HashMap<>(formerValues);
        values.put(former.toLowerCase(Locale.ROOT), current);
        return new Setting<>(key, description, parser, defaultValue, sharedKeys, required, secret, formerKeys,
                values);
    }

    /** The value that took the place of {@code text}, when it is a value the setting formerly had; else empty. */
    public Optional<String> currentValueOf(String text) {
        return Optional.ofNullable(formerValues.get(text.strip().toLowerCase(Locale.ROOT)));
    }

    /** Its own key, then the former ones, then the shared ones: where a value is looked for, in order. */
    public List<String> keys() {
        List<String> keys = new ArrayList<>();
        keys.add(key);
        keys.addAll(formerKeys);
        keys.addAll(sharedKeys);
        return keys;
    }
}
