package ai.mindconnect.agent.management.adapter.file;

import java.util.List;

import ai.mindconnect.agent.management.api.port.out.AgentRepository;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import ai.mindconnect.agent.session.api.domain.InstallationSetting;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Agents on files under the data directory, a folder per namespace. */
public final class FileAgentRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "agent-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(InstallationSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(AgentRepository.class, () -> new FileAgentRepository(registry.setting(InstallationSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
