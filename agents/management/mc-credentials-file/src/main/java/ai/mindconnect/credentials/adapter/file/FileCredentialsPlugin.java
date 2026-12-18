package ai.mindconnect.credentials.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.nio.file.Path;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import ai.mindconnect.credentials.plugin.CredentialsPlugin;
import ai.mindconnect.credentials.plugin.CredentialsRepositoryFactory;
import ai.mindconnect.credentials.port.out.ConnectionRepository;
import ai.mindconnect.credentials.port.out.OAuthProviderRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;

/** The credentials on files under the data directory; the {@link CredentialsPlugin} serves them. */
public final class FileCredentialsPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "credentials";

    @Override
    public String name() {
        return "credentials-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(CredentialsRepositoryFactory.class, () -> {
            Path dataDir = registry.getSetting(SharedSetting.DATA_DIRECTORY);
            ObjectMapper json = registry.get(ObjectMapper.class);
            return new CredentialsRepositoryFactory() {
                @Override public ConnectionRepository connections() { return new FileConnectionRepository(dataDir, json); }
                @Override public OAuthProviderRepository oAuthProviders() {
                    return new FileOAuthProviderRepository(dataDir, json);
                }
            };
        });
    }
}
