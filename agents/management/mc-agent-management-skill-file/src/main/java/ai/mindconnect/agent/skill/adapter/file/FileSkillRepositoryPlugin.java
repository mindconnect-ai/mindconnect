package ai.mindconnect.agent.skill.adapter.file;

import ai.mindconnect.plugin.SharedSetting;
import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Stored skills on files under the data directory, a folder per namespace. */
public final class FileSkillRepositoryPlugin implements Plugin {


    @Override
    public String name() {
        return "skill-repository-file";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SharedSetting.DATA_DIRECTORY);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SkillRepository.class, () -> new FileSkillRepository(registry.setting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
