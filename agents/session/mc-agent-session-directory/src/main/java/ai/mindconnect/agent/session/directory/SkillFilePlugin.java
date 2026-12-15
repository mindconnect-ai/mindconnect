package ai.mindconnect.agent.session.directory;

import java.util.List;
import java.util.function.Supplier;

import ai.mindconnect.agent.session.port.out.SessionSkillResolver;
import ai.mindconnect.plugin.Plugin;
import ai.mindconnect.plugin.PluginRegistry;
import ai.mindconnect.plugin.setting.Setting;

/**
 * Skills from {@code SKILL.md} files: each user's own and those of the project a session works in,
 * the project's winning a name. A source installed after this one — a store of skills — comes below
 * both.
 */
public final class SkillFilePlugin implements Plugin {

    /** Where a user's own skills are, with {@code {user}}; blank for {@code ~/.mindconnect/skills}, {@code off} for none. */
    public static final Setting<String> USER_SKILLS = Setting.text("agent.skills.user-dir",
            "where a user's own skills are, with {user}; blank for ~/.mindconnect/skills, off for none").defaultsTo("");

    @Override
    public String name() {
        return "skill-files";
    }

    @Override
    public List<Setting<?>> settings() {
        return List.of(USER_SKILLS);
    }

    @Override
    public void install(PluginRegistry registry) {
        registry.provide(UserSkillDirectory.class, () -> UserSkillDirectory.of(registry.getSetting(USER_SKILLS)));
        // Made on first use: the user's directory is a setting, read once the host has set it.
        Supplier<SessionSkillResolver> files = new Supplier<>() {
            private SessionSkillResolver made;

            @Override
            public synchronized SessionSkillResolver get() {
                if (made == null) {
                    made = new SkillFiles(registry.get(UserSkillDirectory.class));
                }
                return made;
            }
        };
        registry.contribute(SessionSkillResolver.class, session -> files.get().forSession(session));
    }
}
