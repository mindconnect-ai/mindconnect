package ai.mindconnect.plugin;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

import ai.mindconnect.plugin.setting.Formerly;
import ai.mindconnect.plugin.setting.Secret;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingPrefix;

/** The keys a component of a {@link SettingPrefix} record is read under, as {@link Setting}s. */
final class SettingKey {

    private SettingKey() {
    }

    static RecordComponent[] components(Class<?> type) {
        if (!type.isRecord() || type.getAnnotation(SettingPrefix.class) == null) {
            throw new IllegalArgumentException(type.getName() + " is not a record marked with @SettingPrefix");
        }
        return type.getRecordComponents();
    }

    /** The settings asked for one component, in order: the named key, then the unnamed one with its former keys. */
    static List<Setting<?>> lookup(Class<?> type, String name, RecordComponent component) {
        List<Setting<?>> settings = new ArrayList<>();
        if (name != null) {
            settings.add(setting(type, name, component));
        }
        settings.add(setting(type, null, component));
        return settings;
    }

    /** The setting under the component's key for {@code name}; the unnamed one is also read under its former keys. */
    static Setting<?> setting(Class<?> type, String name, RecordComponent component) {
        String prefix = type.getAnnotation(SettingPrefix.class).value();
        String key = prefix + (name == null ? "" : "." + name) + "." + kebab(component.getName());
        Setting<?> setting = Setting.of(key, component.getName() + " of " + type.getSimpleName(),
                text -> SettingValueParser.parse(component, text)).whenNeeded();
        Formerly formerly = component.getAnnotation(Formerly.class);
        if (name == null && formerly != null) {
            for (String formerKey : formerly.value()) {
                setting = setting.formerly(formerKey);
            }
        }
        return component.getType() == Secret.class ? setting.asSecret() : setting;
    }

    static Object valueOf(RecordComponent component, Object value) {
        try {
            return component.getAccessor().invoke(value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot read " + component.getName() + ": " + e.getMessage(), e);
        }
    }

    /** {@code poolSize} as {@code pool-size}. */
    static String kebab(String name) {
        StringBuilder kebab = new StringBuilder();
        for (char c : name.toCharArray()) {
            if (Character.isUpperCase(c)) {
                kebab.append('-').append(Character.toLowerCase(c));
            } else {
                kebab.append(c);
            }
        }
        return kebab.toString();
    }
}
