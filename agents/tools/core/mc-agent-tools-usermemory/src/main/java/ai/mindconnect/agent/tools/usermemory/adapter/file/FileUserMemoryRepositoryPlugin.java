package ai.mindconnect.agent.tools.usermemory.adapter.file;

import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.tools.usermemory.UserMemoryRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;

/** What the agents remember of their users, on files under the data directory. */
public final class FileUserMemoryRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "user-memory-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(UserMemoryRepository.class, () -> new FileUserMemoryRepository(registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ScopeSupplier.class)));
    }
}
