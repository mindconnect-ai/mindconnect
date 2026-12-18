package ai.mindconnect.user.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.nio.file.Path;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.Setting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.user.plugin.UserPlugin;
import ai.mindconnect.user.plugin.UserRepositoryFactory;
import java.util.List;
import ai.mindconnect.user.port.out.ApiTokenRepository;
import ai.mindconnect.user.port.out.NotificationRepository;
import ai.mindconnect.user.port.out.PreferenceRepository;
import ai.mindconnect.user.port.out.UserRepository;
import ai.mindconnect.user.port.out.UserToolRepository;

/** The users on files, under {@code <dataDir>/system}, written by the runtime's mapper factory. */
public final class FileUserPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "users";

    @Override
    public String name() {
        return "users-file";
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
        registry.provide(UserRepositoryFactory.class, () -> stores(registry));
    }

    private static UserRepositoryFactory stores(PluginRegistry registry) {
        Path dataDir = registry.getSetting(SharedSetting.DATA_DIRECTORY);
        JsonMapperFactory json = registry.get(JsonMapperFactory.class);
        return new UserRepositoryFactory() {
            @Override public UserRepository users() { return new FileUserRepository(dataDir, json); }
            @Override public ApiTokenRepository apiTokens() { return new FileApiTokenRepository(dataDir, json); }
            @Override public UserToolRepository userTools() { return new FileUserToolRepository(dataDir, json); }
            @Override public NotificationRepository notifications() {
                return new FileNotificationRepository(dataDir, json);
            }
            @Override public PreferenceRepository preferences() { return new FilePreferenceRepository(dataDir, json); }
        };
    }
}
