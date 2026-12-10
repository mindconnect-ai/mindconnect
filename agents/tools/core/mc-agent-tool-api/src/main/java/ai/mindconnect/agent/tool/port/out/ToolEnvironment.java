package ai.mindconnect.agent.tool.port.out;

import java.util.Optional;

import ai.mindconnect.plugin.setting.Setting;

/**
 * The services and configuration a host exposes to {@link ToolFactory}
 * instances at bind time. A factory pulls only what it needs and decides itself
 * whether a missing value makes its tool unavailable.
 */
public interface ToolEnvironment {

    /** The key a file tool reads the directory it works in without a session from. */
    String DEFAULT_BASE_DIR = "defaultBaseDir";

    <T> Optional<T> get(Class<T> type);

    Optional<String> getString(String key);

    /**
     * The value of a setting the tool declares as a constant of its own, such as
     * {@code WebSearchToolFactory.API_KEY}: typed, so a program sets it without typing a key.
     * An environment over the settings of a plugin registry reads it there; this default
     * reads the text set under the setting's key, else the setting's default
     * ({@code null} for a setting without one).
     */
    default <T> T setting(Setting<T> setting) {
        return getString(setting.key()).map(setting.parser()).orElse(setting.defaultValue());
    }

    default <T> T require(Class<T> type) {
        return get(type).orElseThrow(() ->
                new IllegalStateException("ToolEnvironment is missing required service: " + type.getName()));
    }

    default String requireString(String key) {
        return getString(key).orElseThrow(() ->
                new IllegalStateException("ToolEnvironment is missing required value: " + key));
    }
}
