package ai.mindconnect.plugin;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import ai.mindconnect.plugin.setting.Secret;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingPrefix;

/** Reads the text set for a component of a {@link SettingPrefix} record as the component's type. */
final class SettingValueParser {

    private static final Setting<Duration> DURATION = Setting.duration("duration", "");
    private static final Setting<Boolean> FLAG = Setting.flag("flag", "");

    private SettingValueParser() {
    }

    /** @throws IllegalArgumentException for text the type cannot be read from, or a type no setting has */
    static Object parse(RecordComponent component, String text) {
        Class<?> type = component.getType();
        String value = text.strip();
        if (type == String.class) {
            return text;
        }
        if (type == Secret.class) {
            return new Secret(text);
        }
        if (type == int.class || type == Integer.class) {
            long number = number(value);
            if (number != (int) number) {
                throw new IllegalArgumentException("too large a number");
            }
            return (int) number;
        }
        if (type == long.class || type == Long.class) {
            return number(value);
        }
        if (type == boolean.class || type == Boolean.class) {
            return FLAG.parser().apply(value);
        }
        if (type == Duration.class) {
            return DURATION.parser().apply(value);
        }
        if (type == Path.class) {
            return Path.of(value);
        }
        if (type.isEnum()) {
            return constant(type, value);
        }
        if (type == List.class && component.getGenericType() instanceof ParameterizedType list
                && list.getActualTypeArguments()[0] == String.class) {
            return Arrays.stream(text.split(",")).map(String::strip).filter(part -> !part.isEmpty()).toList();
        }
        throw new IllegalArgumentException("no setting is of type " + component.getGenericType().getTypeName());
    }

    /** What an unset component without a default holds: {@code null}, or zero or false for a primitive. */
    static Object unset(Class<?> type) {
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == boolean.class) {
            return false;
        }
        return null;
    }

    private static long number(String value) {
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a whole number");
        }
    }

    private static Object constant(Class<?> type, String value) {
        String wanted = value.replace('-', '_');
        for (Object constant : type.getEnumConstants()) {
            if (((Enum<?>) constant).name().equalsIgnoreCase(wanted)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("not one of " + Arrays.stream(type.getEnumConstants())
                .map(constant -> ((Enum<?>) constant).name().toLowerCase(Locale.ROOT).replace('_', '-')).toList());
    }
}
