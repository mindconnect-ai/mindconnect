package ai.mindconnect.agent.management.directory;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.loop.port.out.SkillResolver;
import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.agent.management.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.management.skill.domain.Skill;
import ai.mindconnect.agent.management.skill.port.out.SkillRepository;
import ai.mindconnect.agent.management.skill.service.AccessCheckedSkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Where the skills of an installation come from: the files of the project a session works in and
 * each user's own ({@link SkillFilePlugin}), then the stored ones — kept where a store plugin says,
 * in memory where none does. Two skills of the same name are one: project over user over stored.
 */
public final class SkillSourcePlugin implements Plugin {

    @Override
    public String name() {
        return "skill-sources";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(SkillFilePlugin.USER_SKILLS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(SkillRepository.class, () -> AccessCheckedSkillRepository.of(
                new InMemorySkillRepository(registry.get(ScopeSupplier.class)), registry));
        // The files first: the contribution installed first wins a name.
        new SkillFilePlugin().install(registry);
        registry.contribute(SessionSkillResolver.class, stored(registry));
    }

    /**
     * The stored skills that are switched on, read anew for every call — as the system: which of them a
     * session's user may use is asked where the session picks its skills, once.
     */
    public static SessionSkillResolver stored(PluginRegistry registry) {
        Supplier<SkillRepository> repository = registry.supplier(SkillRepository.class);
        Supplier<List<Skill>> all = () -> repository.get().findAll();
        SkillResolver enabled = () -> registry.find(ScopeSupplier.class).map(scope -> scope.callAsSystem(all))
                .orElseGet(all).stream().filter(Skill::enabled).map(Skill::definition).toList();
        return SessionSkillResolver.of(enabled);
    }
}
