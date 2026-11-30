package ai.mindconnect.agent.management.builder;

import ai.mindconnect.agent.management.directory.SkillSourcePlugin;
import ai.mindconnect.agent.session.api.port.out.SessionSkillResolver;
import ai.mindconnect.agent.session.builder.SessionRuntimeBuilder;
import ai.mindconnect.agent.session.directory.DirectoryPromptPlugin;
import ai.mindconnect.agent.session.directory.ProjectAgentPlugin;
import ai.mindconnect.agent.session.directory.SettingsFilePlugin;
import ai.mindconnect.agent.session.directory.SkillFilePlugin;
import ai.mindconnect.agent.session.directory.UserAgentPlugin;
import ai.mindconnect.agent.skill.port.out.SkillRepository;
import ai.mindconnect.plugin.PluginRegistry;

/**
 * The plugins that read the files around a session, each only where the program switched it on: a
 * server does not read the directories its users work in unless it was told to.
 */
final class DirectoryPlugins {

    private DirectoryPlugins() {
    }

    static void install(SessionRuntimeBuilder sessions, PluginRegistry registry, ManagementPart part) {
        if (part.instructionDirectory != null) {
            sessions.plugin(new DirectoryPromptPlugin())
                    .setting(DirectoryPromptPlugin.USER_INSTRUCTIONS, part.instructionDirectory.toString());
        }
        if (part.skillDirectory != null) {
            sessions.plugin(new SkillSourcePlugin())
                    .setting(SkillFilePlugin.USER_SKILLS, part.skillDirectory.toString());
        } else {
            // The stored skills alone, without the files of a user or a project.
            registry.contribute(SessionSkillResolver.class,
                    SkillSourcePlugin.stored(registry.supplier(SkillRepository.class)));
        }
        if (part.settingsDirectory != null) {
            sessions.plugin(new SettingsFilePlugin())
                    .setting(SettingsFilePlugin.USER_SETTINGS, part.settingsDirectory.toString());
        }
        if (part.projectAgents) {
            sessions.plugin(new ProjectAgentPlugin());
        }
        // After the project's: a project's agent of the same name stands in for the user's.
        if (part.userAgentDirectory != null) {
            sessions.plugin(new UserAgentPlugin())
                    .setting(UserAgentPlugin.USER_AGENTS, part.userAgentDirectory.toString());
        }
    }
}
