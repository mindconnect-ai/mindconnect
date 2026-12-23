package ai.mindconnect.agent.quarkus.session;

import ai.mindconnect.plugin.setting.SettingSource;
import org.eclipse.microprofile.config.Config;

import java.util.Optional;

/** A plugin's setting is the application's configuration property of that name under {@code mindconnect}. */
public record ConfigSettingSource(Config config) implements SettingSource {

    @Override
    public Optional<String> get(String key) {
        return config.getOptionalValue("mindconnect." + key, String.class);
    }
}
