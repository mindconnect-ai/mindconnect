package ai.mindconnect.agent.session.adapter.file;

import java.util.List;
import ai.mindconnect.agent.session.setting.InstallationSetting;
import ai.mindconnect.plugin.setting.Setting;
import java.time.Clock;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.port.out.SessionRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;
import ai.mindconnect.agent.access.port.in.AccessFilterSupplier;

/** Sessions and their messages on files under the data directory, a folder per namespace. */
public final class FileSessionRepositoryPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "sessions";

    @Override
    public String name() {
        return "session-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(SessionRepository.class, () -> new FileSessionRepository(registry.getSetting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class), AccessFilterSupplier.installed(() -> registry.find(AccessFilterSupplier.class))));
        registry.provide(SessionMessageRepository.class, () -> new FileSessionMessageRepository(registry.getSetting(InstallationSetting.DATA_DIRECTORY),
                registry.get(ObjectMapper.class), registry.get(ScopeSupplier.class), Clock.systemUTC()));
    }
}
