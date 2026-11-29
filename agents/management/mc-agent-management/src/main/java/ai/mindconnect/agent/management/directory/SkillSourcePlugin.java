package ai.mindconnect.agent.management.directory;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.scope.ScopeSupplier;
import ai.mindconnect.agent.session.api.port.out.SessionSkillResolver;
import ai.mindconnect.agent.skill.adapter.memory.InMemorySkillRepository;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.Setting;

/**
 * Where the skills of an installation come from: the stored ones — kept where
 * a store plugin says, in memory where none does — each user's own files and
 * the files of the project a session works in.
 */
public final class SkillSourcePlugin implements Plugin {

    /** Where a user's own skills are, with {@code {user}}; blank for {@code ~/.mindconnect/skills}, {@code off} for none. */
    public static final Setting<String> USER_SKILLS = Setting.text("agent.skills.user-dir",
            "where a user's own skills are, with {user}; blank for ~/.mindconnect/skills, off for none").defaultsTo("");

    @Override
    public String name() {
        return "skill-sources";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(USER_SKILLS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provideDefault(SkillRepository.class, () -> new InMemorySkillRepository(registry.get(ScopeSupplier.class)));
        registry.provide(UserSkillDirectory.class, () -> UserSkillDirectory.of(registry.setting(USER_SKILLS)));
        // Made on first use: the user's directory is a setting, read once the host has set it.
        Supplier<SessionSkillResolver> sources = new Supplier<>() {
            private SessionSkillResolver made;

            @Override
            public synchronized SessionSkillResolver get() {
                if (made == null) {
                    made = new SkillSourceResolver(registry.supplier(SkillRepository.class),
                            registry.get(UserSkillDirectory.class));
                }
                return made;
            }
        };
        registry.contribute(SessionSkillResolver.class, session -> sources.get().forSession(session));
    }
}
