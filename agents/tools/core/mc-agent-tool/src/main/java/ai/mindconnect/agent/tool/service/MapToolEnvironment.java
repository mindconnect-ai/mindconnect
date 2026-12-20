package ai.mindconnect.agent.tool.service;

import ai.mindconnect.agent.tool.port.out.ToolEnvironment;
import ai.mindconnect.plugin.setting.Setting;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * The {@link ToolEnvironment}: services and string values from fixed maps, then from lookups asked
 * on every call, and settings from a source of their own.
 *
 * <p>Everywhere the same: a service is found by its exact type, else as the first instance of it; a
 * blank string counts as not set, in the maps, the lookups and the settings alike.
 */
public final class MapToolEnvironment implements ToolEnvironment {

    private final Map<Class<?>, Object> services;
    private final Map<String, String> strings;
    private final Function<Class<?>, Optional<?>> moreServices;
    private final Function<String, Optional<String>> moreStrings;
    private final Function<Setting<?>, Object> settings;

    private MapToolEnvironment(Builder builder) {
        this.services = Map.copyOf(builder.services);
        this.strings = Map.copyOf(builder.strings);
        this.moreServices = builder.moreServices;
        this.moreStrings = builder.moreStrings;
        this.settings = builder.settings;
    }

    public static Builder builder() { return new Builder(); }

    @Override
    public <T> Optional<T> find(Class<T> type) {
        Object value = services.get(type);
        if (value == null) {
            value = services.values().stream().filter(type::isInstance).findFirst().orElse(null);
        }
        if (value == null) {
            value = moreServices.apply(type).filter(type::isInstance).orElse(null);
        }
        return Optional.ofNullable(value).map(type::cast);
    }

    @Override
    public Optional<String> findString(String key) {
        String value = strings.get(key);
        return value != null ? Optional.of(value) : moreStrings.apply(key).filter(text -> !text.isBlank());
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getSetting(Setting<T> setting) {
        if (settings == null) {
            return ToolEnvironment.super.getSetting(setting);
        }
        Object value = settings.apply(setting);
        return value == null || value instanceof String text && text.isBlank()
                ? setting.defaultValue() : (T) value;
    }

    public static final class Builder {
        private final Map<Class<?>, Object> services = new LinkedHashMap<>();
        private final Map<String, String> strings = new HashMap<>();
        private Function<Class<?>, Optional<?>> moreServices = type -> Optional.empty();
        private Function<String, Optional<String>> moreStrings = key -> Optional.empty();
        private Function<Setting<?>, Object> settings;

        public <T> Builder service(Class<T> type, T instance) {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(instance, "instance for " + type.getName());
            services.put(type, instance);
            return this;
        }

        /** A value under {@code key}; a {@code null} or blank one leaves the key unset. */
        public Builder string(String key, String value) {
            if (value == null || value.isBlank()) {
                strings.remove(key);
            } else {
                strings.put(key, value);
            }
            return this;
        }

        /** Asked on every call for a service none of {@link #service} gave: its answers may change. */
        public Builder services(Function<Class<?>, Optional<?>> lookup) {
            this.moreServices = Objects.requireNonNull(lookup, "lookup");
            return this;
        }

        /** Asked on every call for a key none of {@link #string} set: its answers may change. */
        public Builder strings(Function<String, Optional<String>> lookup) {
            this.moreStrings = Objects.requireNonNull(lookup, "lookup");
            return this;
        }

        /**
         * Where {@link ToolEnvironment#getSetting} reads, asked on every call; without one a setting is
         * read from the string under its key. A {@code null} or blank answer means the setting's default.
         */
        public Builder settings(Function<Setting<?>, Object> source) {
            this.settings = Objects.requireNonNull(source, "source");
            return this;
        }

        public MapToolEnvironment build() {
            return new MapToolEnvironment(this);
        }
    }
}
