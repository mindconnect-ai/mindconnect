package ai.mindconnect.agent.management.skill.adapter.file;

import ai.mindconnect.plugin.setting.SharedSetting;
import java.util.List;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.management.skill.service.AccessFollowingSkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;
import com.fasterxml.jackson.databind.ObjectMapper;
import ai.mindconnect.plugin.setting.Persistence;
import ai.mindconnect.plugin.setting.PersistenceSetting;
import ai.mindconnect.plugin.setting.SettingService;

/** Stored skills on files under the data directory, a folder per namespace. */
public final class FileSkillRepositoryPlugin implements Plugin {

    /** The store this plugin keeps on files, where its {@link PersistenceSetting} says {@code file}. */
    private static final String STORE = "skills";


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
        if (registry.get(SettingService.class).get(PersistenceSetting.class, STORE).kind() != Persistence.FILE) {
            return;
        }
        registry.provide(SkillRepository.class, () -> AccessFollowingSkillRepository.of(new FileSkillRepository(
                registry.setting(SharedSetting.DATA_DIRECTORY), registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)), registry));
    }
}
