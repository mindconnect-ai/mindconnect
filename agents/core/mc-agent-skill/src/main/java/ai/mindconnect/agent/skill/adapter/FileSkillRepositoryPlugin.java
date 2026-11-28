package ai.mindconnect.agent.skill.adapter;

import java.nio.file.Path;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Stored skills on files under the data directory, a folder per namespace. */
public final class FileSkillRepositoryPlugin implements Plugin {

    private final Path dataDir;

    public FileSkillRepositoryPlugin(Path dataDir) {
        this.dataDir = dataDir;
    }

    @Override
    public String name() {
        return "skill-repository-file";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SkillRepository.class, () -> new FileSkillRepository(dataDir, registry.get(ObjectMapper.class),
                registry.get(ScopeSupplier.class)));
    }
}
