package ai.mindconnect.agent.skill.adapter;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/** Stored skills kept in memory, gone with the process. */
public final class InMemorySkillRepositoryPlugin implements Plugin {

    @Override
    public String name() {
        return "skill-repository-in-memory";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SkillRepository.class, () -> new InMemorySkillRepository(registry.get(ScopeSupplier.class)));
    }
}
