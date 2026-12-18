package ai.mindconnect.plugin;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import ai.mindconnect.plugin.setting.DefaultValue;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/**
 * {@link SettingService} on the registry's own settings: each key of a component is a
 * {@link Setting} of its own, so a value set in code and one of the setting source are found as
 * for any other setting, and every key read is known to the registry.
 */
final class RegistrySettingService implements SettingService {

    private final PluginRegistry registry;

    RegistrySettingService(PluginRegistry registry) {
        this.registry = registry;
    }

    @Override
    public <T> T get(Class<T> type, String name) {
        RecordComponent[] components = SettingKey.components(type);
        Object[] values = new Object[components.length];
        for (int i = 0; i < components.length; i++) {
            values[i] = value(type, name, components[i]);
        }
        try {
            return type.getDeclaredConstructor(Arrays.stream(components).map(RecordComponent::getType)
                    .toArray(Class<?>[]::new)).newInstance(values);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot make " + type.getSimpleName() + ": " + e.getMessage(), e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public void set(String name, Object value) {
        for (RecordComponent component : SettingKey.components(value.getClass())) {
            Object componentValue = SettingKey.valueOf(component, value);
            if (componentValue != null) {
                registry.set((Setting<Object>) SettingKey.setting(value.getClass(), name, component), componentValue);
            }
        }
    }

    @Override
    public List<Setting<?>> settings(Class<?> type, String name) {
        List<Setting<?>> settings = new ArrayList<>();
        for (RecordComponent component : SettingKey.components(type)) {
            settings.addAll(SettingKey.lookup(type, name, component));
        }
        return settings;
    }

    private Object value(Class<?> type, String name, RecordComponent component) {
        for (Setting<?> setting : SettingKey.lookup(type, name, component)) {
            Optional<?> value = registry.findSetting(setting);
            if (value.isPresent()) {
                return value.get();
            }
        }
        DefaultValue defaultValue = component.getAnnotation(DefaultValue.class);
        if (defaultValue != null) {
            return SettingValueParser.parse(component, defaultValue.value());
        }
        return SettingValueParser.unset(component.getType());
    }
}
