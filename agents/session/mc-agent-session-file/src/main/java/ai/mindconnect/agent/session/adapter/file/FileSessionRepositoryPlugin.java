package ai.mindconnect.agent.session.adapter.file;

import java.util.List;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import java.time.Clock;

import ai.mindconnect.agent.session.api.port.out.SessionMessageRepository;
import ai.mindconnect.agent.session.api.port.out.SessionRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Sessions and their messages on files under the data directory, a folder per namespace. */
public final class FileSessionRepositoryPlugin implements Plugin {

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
        registry.provide(SessionRepository.class, () -> new FileSessionRepository(registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
        registry.provide(SessionMessageRepository.class, () -> new FileSessionMessageRepository(registry.setting(InstallationSetting.DATA_DIRECTORY),
                registry.get(ObjectMapper.class), registry.get(ScopeSupplier.class), Clock.systemUTC()));
    }
}
