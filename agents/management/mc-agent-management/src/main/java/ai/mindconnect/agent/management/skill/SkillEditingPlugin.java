package ai.mindconnect.agent.management.skill;

import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * Offers the {@link SkillEditingService} over the registry's store of skills, as the access plugin decorates it
 * where it is installed.
 */
public final class SkillEditingPlugin implements Plugin {

    @Override
    public String name() {
        return "skill-editing";
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(SkillEditingService.class, () -> new DefaultSkillEditingService(registry));
    }
}
